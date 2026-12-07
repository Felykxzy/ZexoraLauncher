// SPDX-License-Identifier: GPL-3.0-only
#include "Welcome.h"

#include "ZexoraStrings.h"

#include <QDialog>
#include <QFont>
#include <QHBoxLayout>
#include <QLabel>
#include <QPushButton>
#include <QVBoxLayout>

namespace {
void addStep(QVBoxLayout* layout, const QString& title, const QString& text)
{
    auto* heading = new QLabel(title);
    heading->setTextFormat(Qt::PlainText);
    auto font = heading->font();
    font.setBold(true);
    heading->setFont(font);
    layout->addWidget(heading);
    auto* body = new QLabel(text);
    body->setTextFormat(Qt::PlainText);
    body->setWordWrap(true);
    layout->addWidget(body);
}
}

ZexoraWelcomeChoice zexoraWelcome(QWidget* parent)
{
    QDialog dialog(parent);
    dialog.setWindowTitle(zexoraText("Welcome to Zexora", "Добро пожаловать в Zexora", "Ласкаво просимо до Zexora"));
    dialog.setMinimumWidth(460);
    auto* layout = new QVBoxLayout(&dialog);
    layout->setSpacing(8);

    auto* title = new QLabel(zexoraText("Three steps to your first game", "Три шага до первой игры", "Три кроки до першої гри"));
    title->setTextFormat(Qt::PlainText);
    auto font = title->font();
    font.setPointSizeF(font.pointSizeF() * 1.4);
    font.setBold(true);
    title->setFont(font);
    layout->addWidget(title);
    layout->addSpacing(6);

    addStep(layout, zexoraText("1. Sign in with Microsoft", "1. Войдите через Microsoft", "1. Увійдіть через Microsoft"),
            zexoraText("A licensed Minecraft account is needed to play online. You can do this later.",
                       "Для игры нужен лицензионный аккаунт Minecraft. Это можно сделать позже.",
                       "Для гри потрібен ліцензійний акаунт Minecraft. Це можна зробити пізніше."));
    addStep(layout, zexoraText("2. Create your first instance", "2. Создайте первую сборку", "2. Створіть першу збірку"),
            zexoraText("Install Zexora Pack (Fabric 1.21.4 with FPS mods), pick a version yourself, or describe a pack to AI Builder in Tools.",
                       "Установите Zexora Pack (Fabric 1.21.4 с модами для FPS), выберите версию сами или опишите сборку словами в «Инструменты Zexora → AI Builder».",
                       "Встановіть Zexora Pack (Fabric 1.21.4 з модами для FPS), виберіть версію самі або опишіть збірку словами в «Інструменти Zexora → AI Builder»."));
    addStep(layout, zexoraText("3. Make a backup", "3. Сделайте копию", "3. Зробіть копію"),
            zexoraText("Before updating mods, use Help → Zexora backups. A backup restores as a new instance and never overwrites your world.",
                       "Перед обновлением модов откройте «Справка → Резервные копии Zexora». Копия восстанавливается как новая сборка и не затирает мир.",
                       "Перед оновленням модів відкрийте «Довідка → Резервні копії Zexora». Копія відновлюється як нова збірка й не перезаписує світ."));
    layout->addSpacing(10);

    auto choice = ZexoraWelcomeChoice::Later;
    auto* row = new QHBoxLayout;
    auto* later = new QPushButton(zexoraText("Later", "Позже", "Пізніше"));
    auto* account = new QPushButton(zexoraText("Sign in", "Войти в аккаунт", "Увійти в акаунт"));
    auto* instance = new QPushButton(zexoraText("Create instance", "Создать сборку", "Створити збірку"));
    auto* pack = new QPushButton(zexoraText("Install Zexora Pack", "Установить Zexora Pack", "Встановити Zexora Pack"));
    pack->setDefault(true);
    row->addWidget(later);
    row->addStretch(1);
    row->addWidget(account);
    row->addWidget(instance);
    row->addWidget(pack);
    layout->addLayout(row);
    QObject::connect(later, &QPushButton::clicked, &dialog, &QDialog::reject);
    QObject::connect(account, &QPushButton::clicked, &dialog, [&] {
        choice = ZexoraWelcomeChoice::Account;
        dialog.accept();
    });
    QObject::connect(instance, &QPushButton::clicked, &dialog, [&] {
        choice = ZexoraWelcomeChoice::Instance;
        dialog.accept();
    });
    QObject::connect(pack, &QPushButton::clicked, &dialog, [&] {
        choice = ZexoraWelcomeChoice::Pack;
        dialog.accept();
    });
    dialog.exec();
    return choice;
}
