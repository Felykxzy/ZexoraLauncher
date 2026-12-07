// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include <QAction>
#include <QApplication>
#include <QComboBox>
#include <QLineEdit>
#include <QJsonArray>
#include <QJsonDocument>
#include <QJsonObject>
#include <QPlainTextEdit>
#include <QPushButton>
#include <QAbstractButton>
#include <QDir>
#include <QEventLoop>
#include <QFileInfo>
#include <QMessageBox>
#include <QTimer>
#include <QDebug>

#include "Application.h"
#include "InstanceList.h"
#include "ZexoraBackup.h"
#include "ZexoraTools.h"
#include "InstanceImportTask.h"
#include "settings/SettingsObject.h"
#include "updater/ZexoraReleaseCheck.h"
#include <QUrl>
#include "minecraft/MinecraftInstance.h"
#include "minecraft/auth/AccountList.h"
#include "minecraft/PackProfile.h"
#include "tasks/Task.h"
#include "ui/dialogs/ChooseOfflineNameDialog.h"
#include "ui/MainWindow.h"

inline void scheduleZexoraGameTest(Application& app)
{
    const auto root = qEnvironmentVariable("ZEXORA_UI_AUTOTEST");
    const auto mode = qEnvironmentVariable("ZEXORA_GAME_TEST");
    if (qEnvironmentVariable("CI") != "true" || root.isEmpty() ||
        QDir(root).canonicalPath() != QDir::current().canonicalPath() ||
        !QFileInfo::exists(".zexora-ci-fixture") ||
        (mode != QStringLiteral("resolve") && mode != QStringLiteral("demo") && mode != QStringLiteral("pack") && mode != QStringLiteral("backup") && mode != QStringLiteral("migration") && mode != QStringLiteral("account-storage") && mode != QStringLiteral("builder"))) {
        qCritical() << "GameTest: refused non-fixture or unknown mode";
        QTimer::singleShot(0, &app, [] { QCoreApplication::exit(2); });
        return;
    }
    QTimer::singleShot(1000, &app, [&app, mode] {
        if (mode == QStringLiteral("account-storage")) {
            const QDir root = QDir::current();
            AccountList accounts;
            const auto unsafe = root.filePath("account-fixture-dir");
            accounts.setListFilePath(unsafe, false);
            const bool directoryRefused = !accounts.loadList() && !accounts.saveList() && QFileInfo::exists(unsafe + "/sentinel");
            accounts.setListFilePath(root.filePath("account-fixture-link"), false);
            const bool linkRefused = !accounts.loadList() && !accounts.saveList();
            const auto safe = root.filePath("account-fixture-safe.json");
            accounts.setListFilePath(safe, false);
            const bool saved = accounts.saveList() && accounts.loadList();
            const auto perms = QFileInfo(safe).permissions();
            const bool restricted = !(perms & (QFile::ReadGroup | QFile::WriteGroup | QFile::ReadOther | QFile::WriteOther));
            qInfo() << "GameTest ACCOUNT STORAGE" << directoryRefused << linkRefused << saved << restricted;
            QCoreApplication::exit(directoryRefused && linkRefused && saved && restricted ? 0 : 1);
            return;
        }
        if (mode == QStringLiteral("migration")) {
            const auto root = QDir::current();
            const auto instances = root.absoluteFilePath("instances");
            const auto result = zexoraConvertLegacy(root.absoluteFilePath("legacy"), instances);
            const auto refused = zexoraConvertLegacy(root.absoluteFilePath("legacy-unsafe"), instances);
            const auto overlap = zexoraConvertLegacy(root.absoluteFilePath("legacy"), root.absoluteFilePath("legacy/minecraft"));
            qInfo() << "GameTest MIGRATION" << result.ok << result.error << refused.ok << overlap.ok;
            QCoreApplication::exit(result.ok && !refused.ok && !overlap.ok ? 0 : 1);
            return;
        }
        if (mode == QStringLiteral("backup")) {
            const auto source = QDir::current().absoluteFilePath("instances/ci-test");
            QString path, error;
            bool ok = zexoraBackupInstance(source, path, error);
            QString restored;
            if (ok)
                ok = zexoraRestoreBackup(QDir::current().absoluteFilePath("instances"), path, restored, error);
            if (ok)
                qInfo() << "GameTest RESTORE" << restored;
            QString unsafePath, unsafeError;
            ok = ok && !zexoraBackupInstance(QDir::current().absoluteFilePath("instances/unsafe-backup"), unsafePath, unsafeError);

            qInfo() << "GameTest BACKUP" << ok << path << error;
            QCoreApplication::exit(ok ? 0 : 1);
            return;
        }
        if (mode == QStringLiteral("builder")) {
            auto* window = app.showMainWindow();
            auto* action = window->findChild<QAction*>(QStringLiteral("actionZexoraBuilder"));
            if (!action) {
                QCoreApplication::exit(1);
                return;
            }
            app.settings()->set("DownloadGameFilesDuringInstanceCreation", false);
            bool verified = false;
            QTimer interact;
            interact.setSingleShot(true);
            QObject::connect(&interact, &QTimer::timeout, window, [&] {
                auto* dialog = qobject_cast<QDialog*>(QApplication::activeModalWidget());
                if (!dialog)
                    return;
                auto* name = dialog->findChild<QLineEdit*>("builderPackName");
                auto* entry = dialog->findChild<QLineEdit*>("builderModEntry");
                auto* loader = dialog->findChild<QComboBox*>("builderLoader");
                auto* add = dialog->findChild<QPushButton*>("builderAddMod");
                auto* next = dialog->findChild<QPushButton*>("builderNext");
                if (!name || !entry || !loader || !add || !next) {
                    dialog->reject();
                    return;
                }
                name->setText(QStringLiteral("Native Builder CI"));
                loader->setCurrentIndex(loader->findData(QStringLiteral("fabric")));
                entry->setText(QStringLiteral("fabric-api"));
                add->click();
                const auto before = next->text();
                next->click();
                if (before == next->text()) {
                    if (auto* status = dialog->findChild<QPlainTextEdit*>("builderStatus"))
                        qWarning() << "GameTest Builder check failed:" << status->toPlainText();
                    dialog->reject();
                    return;
                }
                verified = true;
                if (!dialog->grab().save("native-builder.png"))
                    qWarning() << "GameTest Builder screenshot could not be saved";
                next->click();
                if (QApplication::activeModalWidget() == dialog)
                    dialog->reject();
            });
            interact.start(30);
            action->trigger();
            interact.stop();
            bool imported = false;
            for (int i = 0; i < app.instances()->count(); ++i) {
                const auto* instance = app.instances()->at(i);
                if (instance->name() == "Native Builder CI") {
                    instance->getPackProfile()->saveNow();
                    QFile profile(QDir(instance->instanceRoot()).filePath("mmc-pack.json"));
                    if (!profile.open(QIODevice::ReadOnly))
                        break;
                    const auto components = QJsonDocument::fromJson(profile.readAll()).object().value("components").toArray();
                    bool minecraft = false;
                    bool fabric = false;
                    for (const auto& component : components) {
                        const auto value = component.toObject();
                        const auto uid = value.value("uid").toString();
                        const auto version = value.value("version").toString();
                        minecraft |= uid == "net.minecraft" && version == "1.21.1";
                        fabric |= uid == "net.fabricmc.fabric-loader" && !version.isEmpty();
                    }
                    const bool hasMod = !QDir(instance->modsRoot()).entryList({ "*.jar" }, QDir::Files).isEmpty();
                    qInfo() << "GameTest Builder imported components and files" << minecraft << fabric << hasMod;
                    imported = minecraft && fabric && hasMod;
                    break;
                }
            }
            qInfo() << "GameTest BUILDER" << verified << imported;
            QCoreApplication::exit(verified && imported ? 0 : 1);
            return;
        }
        if (mode == QStringLiteral("pack")) {
            const auto a = zexoraReleaseVersion(QStringLiteral("3.0.0-alpha.5"));
            const auto b = zexoraReleaseVersion(QStringLiteral("v3.0.0-alpha.10"));
            const auto c = zexoraReleaseVersion(QStringLiteral("3.0.0"));
            if (!a || !b || !c || !(*a < *b && *b < *c) || zexoraReleaseVersion(QStringLiteral("../bad")) || zexoraReleaseVersion(QStringLiteral("v3.0.0\n"))) {
                qCritical() << "GameTest: release version ordering failed";
                QCoreApplication::exit(1);
                return;
            }
            app.settings()->set("DownloadGameFilesDuringInstanceCreation", false);
            const auto packPath = QDir::current().absoluteFilePath("fixture.mrpack");
            auto* import = new InstanceImportTask(QUrl::fromLocalFile(packPath), true, app.showMainWindow());
            import->setName(QStringLiteral("Zexora-CI-Pack"));
            import->setIcon(QStringLiteral("default"));
            import->setConfirmUpdate(false);
            auto* task = app.instances()->wrapInstanceTask(import);
            QObject::connect(task, &Task::finished, &app, [task] {
                qInfo() << "GameTest PACK" << task->wasSuccessful() << task->failReason();
                QCoreApplication::exit(task->wasSuccessful() ? 0 : 1);
            });
            task->start();
            return;
        }
        auto* instance = app.instances()->getInstanceById(QStringLiteral("ci-test"));
        if (!instance) {
            qCritical() << "GameTest: fixture instance missing";
            QCoreApplication::exit(1);
            return;
        }
        if (mode == QStringLiteral("resolve")) {
            auto* pack = instance->getPackProfile();
            if (auto result = pack->reload(Net::Mode::Online); !result) {
                qCritical() << "GameTest: metadata reload failed" << result.error();
                QCoreApplication::exit(1);
                return;
            }
            auto task = pack->getCurrentTask();
            if (task && !task->isFinished()) {
                QEventLoop loop;
                QTimer deadline;
                deadline.setSingleShot(true);
                QObject::connect(&deadline, &QTimer::timeout, &loop, &QEventLoop::quit);
                QObject::connect(task.get(), &Task::finished, &loop, &QEventLoop::quit);
                deadline.start(150000);
                loop.exec();
            }
            if (task && (!task->isFinished() || !task->wasSuccessful())) {
                qCritical() << "GameTest: component resolution failed" << task->failReason();
                QCoreApplication::exit(1);
                return;
            }
            const auto expectedMC = qEnvironmentVariable("ZEXORA_TEST_MC");
            const auto loader = qEnvironmentVariable("ZEXORA_TEST_LOADER");
            const auto loaderVersion = qEnvironmentVariable("ZEXORA_TEST_LOADER_VERSION");
            const auto profile = pack->getProfile();
            if (!profile || profile->getMainClass().isEmpty() ||
                profile->getMinecraftVersion() != expectedMC ||
                pack->getComponentVersion("net.minecraft") != expectedMC ||
                (!loader.isEmpty() && pack->getComponentVersion(loader) != loaderVersion)) {
                qCritical() << "GameTest: unexpected resolved profile";
                QCoreApplication::exit(1);
                return;
            }
            qInfo() << "GameTest PROFILE PASS" << expectedMC << loader << loaderVersion << profile->getMainClass();
            QCoreApplication::exit(0);
            return;
        }
        // Use the existing, official demo mode. Do not create accounts, forge
        // entitlement, alter launch restrictions, or bypass authentication.
        auto* timer = new QTimer(&app);
        QObject::connect(timer, &QTimer::timeout, &app, [] {
            if (auto* dialog = qobject_cast<ChooseOfflineNameDialog*>(QApplication::activeModalWidget())) {
                dialog->setUsername(QStringLiteral("ZexoraCI"));
                dialog->accept();
            } else if (auto* box = qobject_cast<QMessageBox*>(QApplication::activeModalWidget())) {
                if (box->windowTitle() == QStringLiteral("No Accounts") && box->button(QMessageBox::No))
                    box->button(QMessageBox::No)->click();
            }
        });
        timer->start(250);
        if (!app.launch(instance, LaunchMode::Demo)) {
            qCritical() << "GameTest: demo launch request rejected";
            QCoreApplication::exit(1);
        }
    });
}
