// SPDX-License-Identifier: GPL-3.0-only
#include "Diagnostics.h"

#include "BuildConfig.h"
#include "HardwareInfo.h"
#include "ZexoraStrings.h"
#include "minecraft/MinecraftInstance.h"
#include "minecraft/PackProfile.h"

#include <QClipboard>
#include <QApplication>
#include <QDialog>
#include <QDialogButtonBox>
#include <QFileDialog>
#include <QFileInfo>
#include <QLabel>
#include <QMessageBox>
#include <QPlainTextEdit>
#include <QPushButton>
#include <QRegularExpression>
#include <QSaveFile>
#include <QSet>
#include <QSysInfo>
#include <QVBoxLayout>
#include <algorithm>
#include <optional>

namespace {
struct Rule {
    const char* signature;
    QStringList markers;
    const char* en;
    const char* ru;
    const char* uk;
};

const QList<Rule> rules{
    { "java-version", { "unsupportedclassversionerror", "only recognizes class file versions", "minecraft requires java" },
      "Open the instance's Java settings and select the runtime required by this version of Minecraft and its loader.",
      "Открой настройки Java этой сборки и выбери версию, которую требуют Minecraft и загрузчик.",
      "Відкрий налаштування Java цієї збірки та вибери версію, яку потребують Minecraft і завантажувач." },
    { "java-heap", { "outofmemoryerror: java heap space", "gc overhead limit exceeded", "outofmemoryerror: requested array size" },
      "The Java heap ran out of memory. Check the instance memory limit and reduce heavy packs or mods if needed.",
      "Игре не хватило выделенной памяти. Проверь лимит ОЗУ сборки и при необходимости отключи тяжёлые ресурспаки или моды.",
      "Грі забракло виділеної пам'яті. Перевір ліміт ОЗП збірки й за потреби вимкни важкі ресурспаки або моди." },
    { "java-allocation", { "could not reserve enough space", "insufficient memory for the java runtime environment",
                           "invalid maximum heap size", "outofmemoryerror: unable to create native thread" },
      "Java could not reserve memory. Close other applications, lower the instance memory limit, and use a 64-bit Java runtime.",
      "Java не смогла выделить память. Закрой лишние программы, снизь лимит ОЗУ сборки и проверь, что Java 64-битная.",
      "Java не змогла виділити пам'ять. Закрий зайві програми, знизь ліміт ОЗП збірки та перевір, що Java 64-бітна." },
    { "mod-dependency", { "missing mandatory dependencies", "missing dependency", "missing dependencies",
                          "requires any version of", "requires version", "which is missing" },
      "Check the Mods tab for missing libraries. Install the listed dependency for this Minecraft version and loader.",
      "Проверь вкладку «Моды». Установи указанную зависимость для версии Minecraft и загрузчика этой сборки.",
      "Перевір вкладку «Моди». Встанови вказану залежність для версії Minecraft і завантажувача цієї збірки." },
    { "mod-compatibility", { "incompatible mods", "mod resolution failed", "modresolutionexception",
                           "not a valid mod file", "not compatible with this version of minecraft", "requires minecraft" },
      "Check the listed mods' Minecraft and loader versions. Disable the last changed mod, or restore a pre-update backup.",
      "Проверь версии Minecraft и загрузчик у указанных модов. Отключи последний изменённый мод или восстанови копию до обновления.",
      "Перевір версії Minecraft і завантажувач у вказаних модів. Вимкни останній змінений мод або віднови копію до оновлення." },
    { "duplicate-mod", { "duplicate mods found", "duplicate mod id", "duplicate mods detected" },
      "Two files register the same mod. Check the Mods tab for duplicate versions and keep the compatible file.",
      "Два файла подключают один и тот же мод. Найди дубликаты во вкладке «Моды» и оставь совместимый файл.",
      "Два файли підключають той самий мод. Знайди дублікати у вкладці «Моди» й залиш сумісний файл." },
    { "mixin", { "mixin apply failed", "mixintransformererror", "injectionerror" },
      "A mod patch failed. Check the named mod and updates made just before the crash.",
      "Не применилось изменение от мода. Проверь указанный мод и обновления перед вылетом.",
      "Не застосувалася зміна від мода. Перевір указаний мод та оновлення перед вильотом." },
    { "graphics", { "glfw error", "pixel format not accelerated" },
      "Check the GPU driver and the OpenGL version supported by this computer.",
      "Проверь драйвер видеокарты и поддерживаемую версию OpenGL.",
      "Перевір драйвер відеокарти й підтримувану версію OpenGL." },
};

QList<const Rule*> matchedRules(const QString& log)
{
    QList<const Rule*> result;
    for (const auto& rule : rules) {
        if (std::ranges::any_of(rule.markers, [&](const QString& marker) { return log.contains(marker, Qt::CaseInsensitive); }))
            result.append(&rule);
    }
    return result;
}

QString defaultLog(MinecraftInstance* instance)
{
    return instance ? QDir(instance->gameRoot()).filePath("logs/latest.log") : QString();
}

std::optional<QString> readTail(const QString& path)
{
    constexpr qint64 limit = 2 * 1024 * 1024;
    QFile file(path);
    if (!QFileInfo(path).isFile() || !file.open(QIODevice::ReadOnly) || !file.seek(qMax<qint64>(0, file.size() - limit)))
        return std::nullopt;
    const auto data = file.read(limit);
    if (file.error() != QFileDevice::NoError)
        return std::nullopt;
    return QString::fromUtf8(data);
}

QString pickLog(QWidget* parent, const QString& start)
{
    return QFileDialog::getOpenFileName(parent, zexoraText("Select Minecraft log", "Выбери лог Minecraft", "Вибери лог Minecraft"),
                                       start, QStringLiteral("Logs (*.log *.txt);;All files (*)"));
}

QString versionField(const QString& value)
{
    static const QRegularExpression version(QStringLiteral(R"(\A[0-9][0-9A-Za-z.\-+]{0,39}\z)"));
    return version.match(value).hasMatch() ? value : QStringLiteral("—");
}

QString reportHeader(MinecraftInstance* instance)
{
    QStringList lines{ QStringLiteral("Zexora %1 (%2)").arg(BuildConfig.printableVersionString(), BuildConfig.GIT_COMMIT.left(12)),
                       QStringLiteral("OS: %1 %2").arg(QSysInfo::productType(), QSysInfo::productVersion()) };
    if (instance && instance->canEdit()) {
        const auto* profile = instance->getPackProfile();
        lines << QStringLiteral("Minecraft: %1").arg(versionField(profile->getComponentVersion("net.minecraft")));
        const QList<QPair<QString, QString>> loaders{
            { "Forge", "net.minecraftforge" }, { "NeoForge", "net.neoforged" },
            { "Fabric", "net.fabricmc.fabric-loader" }, { "Quilt", "org.quiltmc.quilt-loader" }
        };
        for (const auto& [name, uid] : loaders) {
            const auto version = profile->getComponentVersion(uid);
            if (!version.isEmpty())
                lines << QStringLiteral("%1: %2").arg(name, versionField(version));
        }
        lines << QStringLiteral("Max Java heap: %1 MiB").arg(instance->settings()->get("MaxMemAlloc").toInt());
    }
    return lines.join('\n');
}
}

namespace {
QStringList uniqueSorted(QSet<QString> values)
{
    auto list = values.values();
    std::ranges::sort(list, [](const QString& a, const QString& b) { return a.compare(b, Qt::CaseInsensitive) < 0; });
    if (list.size() > 8)
        list.erase(list.begin() + 8, list.end());
    return list;
}
}

QStringList Zexora::missingMods(const QString& log)
{
    QSet<QString> found;
    // Fabric and Quilt: "... requires any version of mod 'Sodium' (sodium), which is missing!"
    static const QRegularExpression fabric(QStringLiteral(R"(requires [^\r\n]*?of (?:mod )?'?([A-Za-z0-9_.\-]+)'?[^\r\n]*?which is missing)"),
                                           QRegularExpression::CaseInsensitiveOption);
    for (auto it = fabric.globalMatch(log); it.hasNext();)
        found.insert(it.next().captured(1));
    // Forge and NeoForge: "Mod ID: 'architectury', Requested by: 'jei', ..., Actual version: '[MISSING]'"
    static const QRegularExpression forge(
        QStringLiteral(R"(Mod ID: '([A-Za-z0-9_.\-]+)', Requested by: '([A-Za-z0-9_.\-]+)'[^\r\n]*?Actual version: '\[MISSING\]')"));
    for (auto it = forge.globalMatch(log); it.hasNext();)
        found.insert(it.next().captured(1));
    return uniqueSorted(found);
}

QStringList Zexora::mixinMods(const QString& log)
{
    QSet<QString> found;
    static const QRegularExpression mixin(QStringLiteral(R"(Mixin apply for mod ([A-Za-z0-9_.\-]+) failed)"),
                                          QRegularExpression::CaseInsensitiveOption);
    for (auto it = mixin.globalMatch(log); it.hasNext();)
        found.insert(it.next().captured(1).toLower());
    return uniqueSorted(found);
}

int Zexora::recommendedHeapMiB(quint64 totalRamMiB)
{
    if (totalRamMiB == 0)
        return 0;
    // Keep about 3 GiB for the system, round down to a whole GiB, and stay between 2 and 8 GiB.
    const quint64 spare = totalRamMiB > 3072 ? totalRamMiB - 3072 : 0;
    return static_cast<int>(qBound<quint64>(2048, spare / 1024 * 1024, 8192));
}

QList<Zexora::Diagnostic> Zexora::diagnoseLog(const QString& log)
{
    QList<Diagnostic> result;
    for (const auto* rule : matchedRules(log)) {
        Diagnostic diagnosis{ QString::fromLatin1(rule->signature), zexoraText(rule->en, rule->ru, rule->uk), {} };
        if (diagnosis.signature == "mod-dependency") {
            if (const auto mods = missingMods(log); !mods.isEmpty())
                diagnosis.details.append(zexoraText("Missing mods: %1", "Не хватает модов: %1", "Бракує модів: %1").arg(mods.join(QStringLiteral(", "))));
        } else if (diagnosis.signature == "mixin") {
            if (const auto mods = mixinMods(log); !mods.isEmpty())
                diagnosis.details.append(zexoraText("Mod that failed: %1", "Не применился мод: %1", "Не застосувався мод: %1").arg(mods.join(QStringLiteral(", "))));
        }
        result.append(diagnosis);
    }
    return result;
}

QString Zexora::reportLogEvents(const QString& log)
{
    // Export only fixed event identifiers. Raw logs can contain paths, tokens and arbitrary mod output.
    QStringList events;
    for (const auto* rule : matchedRules(log))
        events.append(QString::fromLatin1(rule->signature));
    return events.isEmpty() ? QStringLiteral("No known events.") : events.join('\n');
}

void zexoraDoctor(QWidget* parent, MinecraftInstance* instance)
{
    const auto path = pickLog(parent, defaultLog(instance));
    if (path.isEmpty())
        return;
    const auto log = readTail(path);
    if (!log) {
        QMessageBox::warning(parent, QStringLiteral("Zexora Doctor"),
            zexoraText("Could not read the log.", "Не удалось прочитать лог.", "Не вдалося прочитати лог."));
        return;
    }
    QStringList hints;
    for (const auto& diagnosis : Zexora::diagnoseLog(*log)) {
        auto hint = diagnosis.advice;
        for (const auto& detail : diagnosis.details)
            hint += QStringLiteral("\n") + detail;
        if ((diagnosis.signature == "java-heap" || diagnosis.signature == "java-allocation") && instance && instance->canEdit()) {
            const auto current = instance->settings()->get("MaxMemAlloc").toInt();
            const auto total = HardwareInfo::totalRamMiB();
            const auto wanted = Zexora::recommendedHeapMiB(total);
            if (wanted > 0 && diagnosis.signature == "java-heap" && current >= wanted) {
                hint += QStringLiteral("\n") + zexoraText("Memory is already %1 MiB of %2 MiB on this computer. More will not help; look at heavy mods or resource packs.",
                    "Памяти уже %1 МБ из %2 МБ на этом компьютере. Больше ставить не поможет: ищи тяжёлые моды или ресурспаки.",
                    "Пам'яті вже %1 МБ із %2 МБ на цьому комп'ютері. Більше ставити не допоможе: шукай важкі моди чи ресурспаки.")
                    .arg(current).arg(total);
            } else if (wanted > 0) {
                hint += QStringLiteral("\n") + zexoraText("Now %1 MiB is set; this computer has %2 MiB. Try %3 MiB in the instance memory settings.",
                    "Сейчас задано %1 МБ, на компьютере %2 МБ. Поставь %3 МБ в настройках памяти сборки.",
                    "Зараз задано %1 МБ, на комп'ютері %2 МБ. Постав %3 МБ у налаштуваннях пам'яті збірки.")
                    .arg(current).arg(total).arg(wanted);
            }
        }
        hints.append(hint);
    }
    if (hints.isEmpty())
        hints << zexoraText("No known error found in the end of this log.", "В конце этого лога известные ошибки не найдены.",
                            "У кінці цього логу відомих помилок не знайдено.");
    QMessageBox box(QMessageBox::Information, QStringLiteral("Zexora Doctor"), hints.join(QStringLiteral("\n\n")), QMessageBox::Ok, parent);
    box.setTextFormat(Qt::PlainText);
    box.exec();
}

void zexoraSupportReport(QWidget* parent, MinecraftInstance* instance)
{
    const auto header = reportHeader(instance);
    QDialog dialog(parent);
    dialog.setWindowTitle(zexoraText("Zexora support report", "Отчёт об ошибке Zexora", "Звіт про помилку Zexora"));
    dialog.resize(620, 430);
    auto* layout = new QVBoxLayout(&dialog);
    auto* intro = new QLabel(zexoraText("Preview what will be copied or saved. The report includes settings and known events from the log.",
        "Проверь, что попадёт в файл или буфер обмена. В отчёте — настройки запуска и распознанные события из лога.",
        "Перевір, що потрапить у файл або буфер обміну. У звіті — налаштування запуску та розпізнані події з логу."));
    intro->setWordWrap(true);
    layout->addWidget(intro);
    auto* preview = new QPlainTextEdit;
    preview->setReadOnly(true);
    layout->addWidget(preview, 1);
    auto* buttons = new QDialogButtonBox(QDialogButtonBox::Close);
    layout->addWidget(buttons);
    auto* choose = buttons->addButton(zexoraText("Choose log", "Выбрать лог", "Вибрати лог"), QDialogButtonBox::ActionRole);
    auto* copy = buttons->addButton(zexoraText("Copy", "Копировать", "Копіювати"), QDialogButtonBox::ActionRole);
    auto* save = buttons->addButton(zexoraText("Save report", "Сохранить отчёт", "Зберегти звіт"), QDialogButtonBox::ActionRole);

    auto logPath = defaultLog(instance);
    auto refresh = [&] {
        const auto log = readTail(logPath);
        const auto events = log ? Zexora::reportLogEvents(*log) : QStringLiteral("No readable log selected.");
        preview->setPlainText(header + QStringLiteral("\n\nKnown events from the last 2 MiB of the log:\n") + events);
    };
    QObject::connect(buttons, &QDialogButtonBox::rejected, &dialog, &QDialog::reject);
    QObject::connect(choose, &QPushButton::clicked, &dialog, [&] {
        const auto chosen = pickLog(&dialog, logPath);
        if (!chosen.isEmpty()) {
            logPath = chosen;
            refresh();
        }
    });
    QObject::connect(copy, &QPushButton::clicked, &dialog, [&] { QApplication::clipboard()->setText(preview->toPlainText()); });
    QObject::connect(save, &QPushButton::clicked, &dialog, [&] {
        const auto path = QFileDialog::getSaveFileName(&dialog, dialog.windowTitle(), QStringLiteral("zexora-report.txt"),
                                                       QStringLiteral("Text (*.txt)"));
        if (path.isEmpty())
            return;
        QSaveFile file(path);
        const auto data = preview->toPlainText().toUtf8();
        if (!file.open(QIODevice::WriteOnly) || file.write(data) != data.size() || !file.commit())
            QMessageBox::warning(&dialog, dialog.windowTitle(),
                zexoraText("Could not save the report.", "Не удалось сохранить отчёт.", "Не вдалося зберегти звіт."));
    });
    refresh();
    dialog.exec();
}
