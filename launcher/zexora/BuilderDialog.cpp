// SPDX-License-Identifier: GPL-3.0-only
#include "BuilderDialog.h"

#include "Builder.h"
#include "ZexoraStrings.h"
#include "archive/ArchiveWriter.h"

#include <QComboBox>
#include <QDialog>
#include <QDialogButtonBox>
#include <QEventLoop>
#include <QFormLayout>
#include <QJsonArray>
#include <QLabel>
#include <QMessageBox>
#include <QLineEdit>
#include <QListWidget>
#include <QNetworkAccessManager>
#include <QNetworkProxy>
#include <QNetworkReply>
#include <QPlainTextEdit>
#include <QProgressDialog>
#include <QPushButton>
#include <QRegularExpression>
#include <QSet>
#include <QSpinBox>
#include <QTextDocument>
#include <QTimer>
#include <optional>

namespace {
using namespace Zexora::Builder;

class BuilderRequests {
  public:
    BuilderRequests(QWidget& parent, QNetworkAccessManager& network) : network(network), progress(&parent)
    {
        progress.setLabelText(zexoraText("Contacting mod services…", "Запрашиваем данные о модах…", "Запитуємо дані про моди…"));
        progress.setCancelButtonText(zexoraText("Cancel", "Отмена", "Скасувати"));
        progress.setRange(0, 0);
        progress.setWindowModality(Qt::WindowModal);
        progress.setMinimumDuration(0);
        progress.show();
        local.setProxy(QNetworkProxy::NoProxy);
    }

    CatalogRequest catalog()
    {
        return [this](Source source, const QString& path, const QUrlQuery& query) {
            const auto base = source == Source::Modrinth ? QStringLiteral("https://api.modrinth.com/v2/")
                                                        : QStringLiteral("https://meta.prismlauncher.org/v1/");
            QUrl url(base + path);
            url.setQuery(query);
            return fetch(url, {}, 25, network);
        };
    }

    PlanRequest planner()
    {
        return [this](const QUrl& url, const QByteArray& data) {
            if (url.host() == QStringLiteral("127.0.0.1"))
                return fetch(url, data, data.isEmpty() ? 10 : 100, local);
            return fetch(url, data, 75, network);
        };
    }

    bool cancelled() const { return progress.wasCanceled(); }

  private:
    Result<QJsonDocument> fetch(const QUrl& url, const QByteArray& data, int seconds, QNetworkAccessManager& manager)
    {
        if (cancelled())
            return std::unexpected(QString());

        QNetworkRequest request(url);
        request.setAttribute(QNetworkRequest::RedirectPolicyAttribute, QNetworkRequest::SameOriginRedirectPolicy);
        request.setAttribute(QNetworkRequest::CookieLoadControlAttribute, QNetworkRequest::Manual);
        request.setAttribute(QNetworkRequest::CookieSaveControlAttribute, QNetworkRequest::Manual);
        request.setAttribute(QNetworkRequest::AuthenticationReuseAttribute, QNetworkRequest::Manual);
        request.setRawHeader("Accept", "application/json");
        request.setRawHeader("User-Agent", "ZexoraLauncher (Felykxzy/ZexoraLauncher)");
        request.setHeader(QNetworkRequest::ContentTypeHeader, "application/json");
        request.setTransferTimeout(seconds * 1000);

        auto* reply = data.isEmpty() ? manager.get(request) : manager.post(request, data);
        QEventLoop loop;
        QTimer deadline;
        deadline.setSingleShot(true);
        QObject::connect(reply, &QNetworkReply::finished, &loop, &QEventLoop::quit);
        QObject::connect(&progress, &QProgressDialog::canceled, reply, &QNetworkReply::abort);
        QObject::connect(&deadline, &QTimer::timeout, reply, &QNetworkReply::abort);
        constexpr qint64 maxBytes = 8 * 1024 * 1024;
        QObject::connect(reply, &QNetworkReply::readyRead, reply, [reply] {
            if (reply->bytesAvailable() > maxBytes)
                reply->abort();
        });
        deadline.start(seconds * 1000);
        if (!reply->isFinished())
            loop.exec();

        const auto code = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
        const auto error = reply->error();
        const auto bytes = reply->read(maxBytes + 1);
        reply->deleteLater();
        if (cancelled())
            return std::unexpected(QString());
        if (code == 429)
            return std::unexpected(zexoraText("Request limit reached. Try again later.", "Лимит запросов исчерпан. Попробуй позже.",
                                             "Ліміт запитів вичерпано. Спробуй пізніше."));
        if (error != QNetworkReply::NoError || code < 200 || code >= 300 || bytes.size() > maxBytes) {
            return std::unexpected(zexoraText("Could not contact %1. HTTP status: %2.", "Не удалось получить данные от %1. Код HTTP: %2.",
                                             "Не вдалося отримати дані від %1. Код HTTP: %2.")
                                       .arg(url.host(), code == 0 ? QStringLiteral("—") : QString::number(code)));
        }
        QJsonParseError parseError;
        const auto result = QJsonDocument::fromJson(bytes, &parseError);
        if (parseError.error != QJsonParseError::NoError)
            return std::unexpected(zexoraText("The service returned invalid data.", "Сервис вернул некорректные данные.",
                                             "Сервіс повернув некоректні дані."));
        return result;
    }

    QNetworkAccessManager& network;
    QProgressDialog progress;
    QNetworkAccessManager local;
};

Result<> writePack(const QString& output, const QJsonObject& manifest)
{
    MMCZip::ArchiveWriter archive(output);
    TRY(archive.open());
    TRY(archive.addFile(QStringLiteral("modrinth.index.json"), QJsonDocument(manifest).toJson()));
    return archive.close();
}

}

QString zexoraBuildPack(QWidget* parent, QNetworkAccessManager& network, const QString& output)
{
    QDialog dialog(parent);
    dialog.setWindowTitle(QStringLiteral("Zexora · AI Builder"));
    dialog.resize(880, 610);
    auto* root = new QVBoxLayout(&dialog);
    auto* columns = new QHBoxLayout;
    root->addLayout(columns, 1);

    auto* form = new QFormLayout;
    form->setFieldGrowthPolicy(QFormLayout::AllNonFixedFieldsGrow);
    columns->addLayout(form, 1);
    auto* name = new QLineEdit;
    name->setObjectName(QStringLiteral("builderPackName"));
    name->setPlaceholderText(QStringLiteral("Zexora Builder"));
    name->setMaxLength(80);
    form->addRow(zexoraText("Pack name", "Название сборки", "Назва збірки"), name);

    auto* minecraft = new QLineEdit(QStringLiteral("1.21.1"));
    minecraft->setMaxLength(128);
    form->addRow(QStringLiteral("Minecraft"), minecraft);

    auto* loader = new QComboBox;
    loader->setObjectName(QStringLiteral("builderLoader"));
    loader->addItem(zexoraText("Automatic", "Авто", "Авто"), QString());
    for (const auto& id : loaders())
        loader->addItem(loaderName(id), id);
    form->addRow(zexoraText("Mod loader", "Загрузчик", "Завантажувач"), loader);

    auto* version = new QLineEdit;
    version->setPlaceholderText(zexoraText("Automatic", "Авто", "Авто"));
    version->setMaxLength(128);
    form->addRow(zexoraText("Loader version", "Версия загрузчика", "Версія завантажувача"), version);

    auto* source = new QComboBox;
    source->addItems({ zexoraText("Zexora cloud AI", "Облачный ИИ Zexora", "Хмарний ШІ Zexora"),
                       zexoraText("Manual selection", "Ручной подбор", "Ручний добір"),
                       zexoraText("Installed local model", "Локальная модель", "Локальна модель") });
    form->addRow(zexoraText("Mod selection", "Подбор модов", "Добір модів"), source);
    auto* model = new QLineEdit;
    model->setMaxLength(128);
    form->addRow(zexoraText("Ollama model", "Модель Ollama", "Модель Ollama"), model);

    auto* wish = new QPlainTextEdit;
    wish->setPlaceholderText(zexoraText("Describe your modpack", "Например, выживание с друзьями и голосовым чатом",
                                        "Наприклад, виживання з друзями й голосовим чатом"));
    form->addRow(wish);

    auto* limit = new QSpinBox;
    limit->setRange(1, maxSuggestedMods);
    limit->setValue(Options{}.suggestedMods);
    form->addRow(zexoraText("Maximum suggested mods", "Лимит рекомендаций ИИ", "Ліміт рекомендацій ШІ"), limit);

    auto* notice = new QLabel(zexoraText("Zexora sends the description, Minecraft version, loader and mod limit to OpenRouter.",
                                        "Zexora отправит описание, версию Minecraft, загрузчик и лимит модов в OpenRouter.",
                                        "Zexora надішле опис, версію Minecraft, завантажувач і ліміт модів в OpenRouter."));
    notice->setWordWrap(true);
    form->addRow(notice);

    auto* suggest = new QPushButton(zexoraText("Suggest mods", "Подобрать моды", "Підібрати моди"));
    form->addRow(suggest);

    auto* searchRow = new QHBoxLayout;
    auto* query = new QLineEdit;
    query->setMaxLength(128);
    query->setPlaceholderText(zexoraText("Modrinth mod name", "Название мода на Modrinth", "Назва мода на Modrinth"));
    auto* searchButton = new QPushButton(zexoraText("Search", "Найти", "Знайти"));
    searchRow->addWidget(query, 1);
    searchRow->addWidget(searchButton);
    form->addRow(searchRow);

    auto* results = new QListWidget;
    results->setSelectionMode(QAbstractItemView::ExtendedSelection);
    results->setMinimumHeight(90);
    form->addRow(results);
    auto* addMatches = new QPushButton(zexoraText("Add selected mods", "Добавить выбранные моды", "Додати вибрані моди"));
    addMatches->setEnabled(false);
    form->addRow(addMatches);

    auto* right = new QVBoxLayout;
    columns->addLayout(right, 1);
    right->addWidget(new QLabel(zexoraText("Mods in this pack", "Моды в сборке", "Моди у збірці")));
    auto* list = new QListWidget;
    list->setSelectionMode(QAbstractItemView::ExtendedSelection);
    right->addWidget(list, 2);
    auto* description = new QLabel;
    description->setTextFormat(Qt::PlainText);
    description->setWordWrap(true);
    description->hide();
    right->addWidget(description);
    auto* addRow = new QHBoxLayout;
    auto* entry = new QLineEdit;
    entry->setObjectName(QStringLiteral("builderModEntry"));
    entry->setPlaceholderText(zexoraText("Modrinth IDs, separated by spaces", "ID модов Modrinth через пробел", "ID модів Modrinth через пробіл"));
    entry->setMaxLength(15000);
    auto* add = new QPushButton(zexoraText("Add by ID", "Добавить по ID", "Додати за ID"));
    add->setObjectName(QStringLiteral("builderAddMod"));
    addRow->addWidget(entry, 1);
    addRow->addWidget(add);
    right->addLayout(addRow);
    auto* remove = new QPushButton(zexoraText("Remove selected mods", "Убрать выбранные моды", "Прибрати вибрані моди"));
    right->addWidget(remove);
    auto* status = new QPlainTextEdit;
    status->setObjectName(QStringLiteral("builderStatus"));
    status->setReadOnly(true);
    status->setMaximumHeight(120);
    status->setMinimumHeight(75);
    right->addWidget(status, 1);

    auto* buttons = new QDialogButtonBox;
    auto* cancel = buttons->addButton(zexoraText("Cancel", "Отмена", "Скасувати"), QDialogButtonBox::RejectRole);
    auto* next = buttons->addButton(QString(), QDialogButtonBox::ActionRole);
    next->setObjectName(QStringLiteral("builderNext"));
    root->addWidget(buttons);
    QObject::connect(cancel, &QPushButton::clicked, &dialog, &QDialog::reject);

    std::optional<Pack> verified;
    QString createdName;
    auto options = [&] {
        const auto id = loader->currentData().toString();
        return Options{ minecraft->text().trimmed(), id, id.isEmpty() ? QString() : version->text().trimmed(), limit->value() };
    };
    auto selectedMods = [&] {
        QStringList projects;
        for (int i = 0; i < list->count(); ++i) {
            auto* item = list->item(i);
            if (item->checkState() == Qt::Checked)
                projects.append(item->data(Qt::UserRole).toString());
        }
        return projects;
    };
    auto invalidate = [&] {
        verified.reset();
        const auto count = selectedMods().size();
        status->setPlainText(zexoraText("Mods selected: %1", "Выбрано модов: %1", "Вибрано модів: %1").arg(count));
        next->setText(zexoraText("Check compatibility", "Проверить совместимость", "Перевірити сумісність"));
        next->setEnabled(count > 0 && !options().minecraft.isEmpty() && entry->text().trimmed().isEmpty());
    };
    auto addProjects = [&](const QList<Mod>& mods) {
        QSet<QString> added;
        for (int i = 0; i < list->count(); ++i)
            added.insert(list->item(i)->data(Qt::UserRole).toString());
        QList<Mod> newMods;
        for (const auto& mod : mods) {
            if (!added.contains(mod.slug)) {
                added.insert(mod.slug);
                newMods.append(mod);
            }
        }
        if (added.size() > 100) {
            status->setPlainText(zexoraText("Up to 100 projects.", "Можно добавить до 100 модов.", "Можна додати до 100 модів."));
            return false;
        }
        for (const auto& mod : newMods) {
            auto* item = new QListWidgetItem(mod.title, list);
            item->setData(Qt::UserRole, mod.slug);
            item->setData(Qt::UserRole + 1, mod.description);
            item->setToolTip(Qt::convertFromPlainText(mod.description, Qt::WhiteSpaceNormal));
            item->setCheckState(Qt::Checked);
        }
        if (!newMods.isEmpty()) {
            list->setCurrentRow(list->count() - newMods.size());
            invalidate();
        }
        return true;
    };
    auto addById = [&] {
        static const QRegularExpression separator(QStringLiteral(R"([\s,]+)"));
        static const QRegularExpression token(QStringLiteral(R"(\A[A-Za-z0-9][A-Za-z0-9_.+\-]{0,127}\z)"));
        QList<Mod> mods;
        for (const auto& slug : entry->text().split(separator, Qt::SkipEmptyParts)) {
            if (!token.match(slug).hasMatch()) {
                status->setPlainText(zexoraText("Invalid project ID: %1", "Некорректный ID мода: %1", "Некоректний ID мода: %1").arg(slug));
                return;
            }
            mods.append({ slug, slug, {} });
        }
        if (addProjects(mods))
            entry->clear();
    };
    QObject::connect(add, &QPushButton::clicked, &dialog, addById);
    QObject::connect(entry, &QLineEdit::returnPressed, &dialog, addById);
    QObject::connect(entry, &QLineEdit::textChanged, &dialog, invalidate);
    QObject::connect(list, &QListWidget::itemChanged, &dialog, invalidate);
    QObject::connect(list, &QListWidget::currentItemChanged, &dialog, [&](QListWidgetItem* item) {
        const auto text = item ? item->data(Qt::UserRole + 1).toString() : QString();
        description->setText(text);
        description->setVisible(!text.isEmpty());
    });
    QObject::connect(remove, &QPushButton::clicked, &dialog, [&] {
        qDeleteAll(list->selectedItems());
        invalidate();
    });
    QObject::connect(minecraft, &QLineEdit::textChanged, &dialog, [&] { results->clear(); invalidate(); });
    QObject::connect(version, &QLineEdit::textChanged, &dialog, invalidate);
    auto updateLoader = [&] {
        form->setRowVisible(version, !options().loader.isEmpty());
        results->clear();
        invalidate();
    };
    QObject::connect(loader, &QComboBox::currentIndexChanged, &dialog, updateLoader);

    auto updateSource = [&] {
        const int index = source->currentIndex();
        form->setRowVisible(model, index == 2);
        form->setRowVisible(wish, index != 1);
        form->setRowVisible(limit, index != 1);
        form->setRowVisible(notice, index == 0);
        form->setRowVisible(suggest, index != 1);
    };
    QObject::connect(source, &QComboBox::currentIndexChanged, &dialog, updateSource);
    QObject::connect(suggest, &QPushButton::clicked, &dialog, [&] {
        BuilderRequests requests(dialog, network);
        const auto mods = Zexora::Builder::suggest(wish->toPlainText().trimmed(), options(),
            source->currentIndex() == 2 ? Planner::Local : Planner::Cloud, model->text().trimmed(), requests.catalog(), requests.planner());
        if (mods)
            addProjects(*mods);
        else if (!requests.cancelled())
            status->setPlainText(mods.error());
    });

    auto searchMods = [&] {
        BuilderRequests requests(dialog, network);
        const auto mods = search(query->text().trimmed(), options(), requests.catalog());
        if (!mods) {
            if (!requests.cancelled())
                status->setPlainText(mods.error());
            return;
        }
        results->clear();
        for (const auto& mod : *mods) {
            auto* item = new QListWidgetItem(mod.title, results);
            item->setData(Qt::UserRole, mod.slug);
            item->setData(Qt::UserRole + 1, mod.description);
            item->setToolTip(Qt::convertFromPlainText(mod.description, Qt::WhiteSpaceNormal));
        }
        if (mods->isEmpty())
            status->setPlainText(zexoraText("No mods found for these settings.", "Для этих настроек моды не найдены.",
                                           "Для цих налаштувань модів не знайдено."));
    };
    auto addResults = [&](const QList<QListWidgetItem*>& items) {
        QList<Mod> mods;
        for (auto* item : items)
            mods.append({ item->data(Qt::UserRole).toString(), item->text(), item->data(Qt::UserRole + 1).toString() });
        addProjects(mods);
    };
    QObject::connect(searchButton, &QPushButton::clicked, &dialog, searchMods);
    QObject::connect(query, &QLineEdit::returnPressed, &dialog, searchMods);
    QObject::connect(results, &QListWidget::itemSelectionChanged, &dialog, [&] { addMatches->setEnabled(!results->selectedItems().isEmpty()); });
    QObject::connect(results, &QListWidget::itemDoubleClicked, &dialog, [&](QListWidgetItem* item) { addResults({ item }); });
    QObject::connect(addMatches, &QPushButton::clicked, &dialog, [&] { addResults(results->selectedItems()); });

    QObject::connect(next, &QPushButton::clicked, &dialog, [&] {
        if (verified) {
            auto manifest = verified->manifest;
            if (!name->text().trimmed().isEmpty())
                manifest.insert("name", name->text().trimmed());
            const auto result = writePack(output, manifest);
            if (result) {
                createdName = manifest.value("name").toString();
                dialog.accept();
            } else {
                status->setPlainText(result.error());
            }
            return;
        }
        BuilderRequests requests(dialog, network);
        const auto pack = resolve(selectedMods(), options(), requests.catalog());
        if (!pack) {
            if (!requests.cancelled())
                status->setPlainText(pack.error());
            return;
        }
        verified = *pack;
        auto summary = zexoraText("Minecraft %1 · %2 %3 · %4 mod files", "Minecraft %1 · %2 %3 · файлов модов: %4",
                                  "Minecraft %1 · %2 %3 · файлів модів: %4")
                           .arg(options().minecraft, pack->loader, pack->version)
                           .arg(pack->manifest.value("files").toArray().size());
        if (!pack->dependencies.isEmpty()) {
            summary += '\n' + zexoraText("Required dependencies added:", "Добавятся обязательные зависимости:",
                                          "Додадуться обов'язкові залежності:") + '\n' + pack->dependencies.join('\n');
        }
        status->setPlainText(summary);
        next->setText(zexoraText("Create pack", "Создать сборку", "Створити збірку"));
    });

    for (auto* button : dialog.findChildren<QPushButton*>())
        button->setAutoDefault(false);
    updateLoader();
    updateSource();
    return dialog.exec() == QDialog::Accepted ? createdName : QString();
}

QString zexoraBuildPinnedPack(QWidget* parent, QNetworkAccessManager& network, const QString& output, QString& error)
{
    const auto& pinned = Zexora::Builder::pinnedPack();
    error.clear();
    const auto resolved = [&]() -> Result<ResolvedPreset> {
        BuilderRequests requests(*parent, network);
        auto result = resolvePreset(pinned, requests.catalog());
        if (requests.cancelled())
            return std::unexpected(QString());
        return result;
    }();
    if (!resolved) {
        error = resolved.error();
        return {};
    }
    if (resolved->projects != pinned.attempts.first()) {
        const auto prompt = zexoraText(
            "The full pack is incompatible. Install these mods and their dependencies instead?\n\n%1",
            "Полный набор несовместим. Установить эти моды и их зависимости?\n\n%1",
            "Повний набір несумісний. Встановити ці моди та їхні залежності?\n\n%1");
        if (QMessageBox::question(parent, pinned.name, prompt.arg(resolved->projects.join(", ")),
                                  QMessageBox::Yes | QMessageBox::Cancel, QMessageBox::Cancel) != QMessageBox::Yes)
            return {};
    }
    const auto written = writePack(output, resolved->pack.manifest);
    if (!written) {
        error = written.error();
        return {};
    }
    return pinned.name;
}
