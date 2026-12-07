// SPDX-License-Identifier: GPL-3.0-only
#include "Showcase.h"

#include "Application.h"
#include "InstanceList.h"
#include "MMCTime.h"
#include "ZexoraStrings.h"
#include "icons/IconList.h"
#include "minecraft/MinecraftInstance.h"
#include "minecraft/PackProfile.h"

#include <QDateTime>
#include <QDialog>
#include <QDialogButtonBox>
#include <QLabel>
#include <QListWidget>
#include <QLocale>
#include <QPushButton>
#include <QVBoxLayout>
#include <algorithm>

void zexoraShowcase(QWidget* parent, InstanceList& instances)
{
    QDialog dialog(parent);
    dialog.setWindowTitle(zexoraText("Instance showcase", "Витрина сборок", "Вітрина збірок"));
    dialog.resize(760, 475);
    auto* layout = new QVBoxLayout(&dialog);
    auto* overview = new QLabel;
    overview->setTextFormat(Qt::PlainText);
    layout->addWidget(overview);
    auto* cards = new QListWidget;
    cards->setViewMode(QListView::IconMode);
    cards->setResizeMode(QListView::Adjust);
    cards->setMovement(QListView::Static);
    cards->setGridSize(QSize(170, 103));
    cards->setIconSize(QSize(52, 52));
    cards->setWordWrap(true);
    layout->addWidget(cards, 1);
    auto* details = new QLabel;
    details->setTextFormat(Qt::PlainText);
    details->setWordWrap(true);
    layout->addWidget(details);
    auto* buttons = new QDialogButtonBox(QDialogButtonBox::Close);
    auto* play = buttons->addButton(zexoraText("Play", "Играть", "Грати"), QDialogButtonBox::ActionRole);
    layout->addWidget(buttons);

    const auto duration = [](qint64 seconds) {
        return Time::prettifyDuration(seconds, APPLICATION->settings()->get("ShowGameTimeWithoutDays").toBool());
    };
    auto currentInstance = [&]() -> MinecraftInstance* {
        const auto* item = cards->currentItem();
        return item ? instances.getInstanceById(item->data(Qt::UserRole).toString()) : nullptr;
    };
    auto refreshDetails = [&] {
        const auto* instance = currentInstance();
        play->setEnabled(instance && instance->canLaunch() && !instance->isRunning());
        details->clear();
        if (!instance)
            return;
        const auto lastLaunch = instance->lastLaunch();
        const auto version = instance->getPackProfile()->getComponentVersion("net.minecraft");
        details->setText(zexoraText("Minecraft %1 · Total %2 · Last session %3 · Last launch %4",
                                    "Minecraft %1 · Всего %2 · Последняя сессия %3 · Запуск %4",
                                    "Minecraft %1 · Усього %2 · Остання сесія %3 · Запуск %4")
                             .arg(version.isEmpty() ? QStringLiteral("—") : version, duration(instance->totalTimePlayed()),
                                  duration(instance->lastTimePlayed()),
                                  lastLaunch <= 0 ? QStringLiteral("—")
                                                  : QLocale().toString(QDateTime::fromMSecsSinceEpoch(lastLaunch), QLocale::ShortFormat)));
    };
    auto refresh = [&] {
        const auto* item = cards->currentItem();
        const auto selectedId = item ? item->data(Qt::UserRole).toString() : QString();
        cards->clear();
        QList<MinecraftInstance*> sorted;
        for (int i = 0; i < instances.count(); ++i)
            sorted.append(instances.at(i));
        std::stable_sort(sorted.begin(), sorted.end(), [](const MinecraftInstance* a, const MinecraftInstance* b) {
            return a->lastLaunch() > b->lastLaunch();
        });
        for (const auto* instance : sorted) {
            auto* tile = new QListWidgetItem(APPLICATION->icons()->getIcon(instance->iconKey()), instance->name(), cards);
            tile->setData(Qt::UserRole, instance->id());
            if (instance->id() == selectedId)
                cards->setCurrentItem(tile);
        }
        if (!cards->currentItem() && cards->count())
            cards->setCurrentRow(0);
        overview->setText(zexoraText("Instances: %1 · Total game time: %2", "Сборок: %1 · Время игры: %2", "Збірок: %1 · Час гри: %2")
                              .arg(cards->count()).arg(duration(instances.getTotalPlayTime())));
        refreshDetails();
    };
    auto launch = [&] {
        if (auto* instance = currentInstance(); instance && instance->canLaunch() && !instance->isRunning()) {
            dialog.accept();
            APPLICATION->launch(instance);
        }
    };
    QObject::connect(buttons, &QDialogButtonBox::rejected, &dialog, &QDialog::reject);
    QObject::connect(play, &QPushButton::clicked, &dialog, launch);
    QObject::connect(cards, &QListWidget::itemDoubleClicked, &dialog, launch);
    QObject::connect(cards, &QListWidget::currentItemChanged, &dialog, refreshDetails);
    QObject::connect(&instances, &InstanceList::instancesChanged, &dialog, refresh);
    refresh();
    dialog.exec();
}
