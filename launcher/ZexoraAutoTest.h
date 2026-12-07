// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include <QAction>
#include <QAbstractItemView>
#include <QApplication>
#include <QDialog>
#include <QDir>
#include <QFile>
#include <QFileInfo>
#include <QFontMetrics>
#include <QIcon>
#include <QLabel>
#include <QImage>
#include <QPalette>
#include <QPixmap>
#include <QTimer>
#include <QWidget>
#include <QDebug>

#include "Application.h"
#include "translations/TranslationsModel.h"
#include <QRegularExpression>
#include "ui/MainWindow.h"

inline bool zexoraCapture(QWidget* widget, const QString& name)
{
    if (!widget || !widget->isVisible() || widget->width() < 200 || widget->height() < 150) {
        qWarning() << "AutoTest: invalid or invisible widget" << name;
        return false;
    }
    widget->repaint();
    const auto pixmap = widget->grab();
    if (pixmap.isNull() || !pixmap.save("autotest-shots/" + name + ".png")) {
        qWarning() << "AutoTest: screenshot failed" << name;
        return false;
    }
    qInfo() << "AutoTest: captured" << name << widget->metaObject()->className() << widget->size();
    return true;
}

inline bool zexoraTestDialog(MainWindow* window, const char* actionName, const char* expected, const QString& file)
{
    auto* action = window->findChild<QAction*>(QString::fromLatin1(actionName));
    if (!action || !action->isEnabled()) {
        qWarning() << "AutoTest: action unavailable" << actionName;
        return false;
    }
    bool captured = false;
    QTimer timer;
    timer.setSingleShot(true);
    QObject::connect(&timer, &QTimer::timeout, window, [&] {
        auto* dialog = qobject_cast<QDialog*>(QApplication::activeModalWidget());
        if (!dialog || !dialog->inherits(expected)) {
            qWarning() << "AutoTest: unexpected modal for" << actionName
                       << (dialog ? dialog->metaObject()->className() : "none");
        } else {
            captured = zexoraCapture(dialog, file);
        }
        // All test actions run against disposable data; never accept a dialog.
        if (dialog)
            dialog->reject();
    });
    timer.start(1800);
    action->trigger();
    timer.stop();
    return captured;
}

inline void scheduleZexoraAutoTest(Application& app)
{
    // Test builds are opt-in. Never operate on real launcher data.
    if (qEnvironmentVariable("CI") != "true" || !qEnvironmentVariableIsSet("ZEXORA_UI_AUTOTEST"))
        return;
    const QString requested = qEnvironmentVariable("ZEXORA_UI_AUTOTEST");
    if (requested.isEmpty() || QDir(requested).canonicalPath() != QDir::current().canonicalPath() ||
        !QFileInfo::exists(".zexora-ci-fixture")) {
        qCritical() << "AutoTest: refused non-fixture directory";
        QTimer::singleShot(0, &app, [] { QCoreApplication::exit(2); });
        return;
    }
    QTimer::singleShot(1200, &app, [&app] {
        bool ok = QDir().mkpath("autotest-shots");
        const auto locale = qEnvironmentVariable("ZEXORA_TEST_LOCALE");
        if ((locale.startsWith("ru") || locale.startsWith("uk")) && !app.translations()->selectLanguage(locale)) {
            qCritical() << "AutoTest: Localized catalog could not be installed";
            ok = false;
        }
        auto* window = app.showMainWindow();
        if (!window) {
            QCoreApplication::exit(2);
            return;
        }
        window->resize(1200, 760);
        window->show();
        QTimer::singleShot(1000, &app, [window, ok]() mutable {
            if ((qEnvironmentVariable("ZEXORA_TEST_LOCALE").startsWith("ru") || qEnvironmentVariable("ZEXORA_TEST_LOCALE").startsWith("uk"))) {
                const auto* action = window->findChild<QAction*>(QStringLiteral("actionSettings"));
                const QRegularExpression cyrillic(QStringLiteral("[А-Яа-яЁё]"));
                if (!action || !cyrillic.match(action->text()).hasMatch()) {
                    qCritical() << "AutoTest: settings action is not localized";
                    ok = false;
                }
            }
            const auto* lib = window->findChild<QLabel*>(QStringLiteral("zexoraLibraryTitle"));
            const auto lang = qEnvironmentVariable("ZEXORA_TEST_LOCALE");
            if (!lib || (lang.startsWith("ru") && lib->text() != QString::fromUtf8("Библиотека")) ||
                (lang.startsWith("uk") && lib->text() != QString::fromUtf8("Бібліотека"))) {
                qCritical() << "AutoTest: Zexora library localization mismatch";
                ok = false;
            }
            QFontMetrics metrics(window->font());
            // Check representative Latin and Cyrillic glyphs, including Ukrainian.
            const QString sample = QString::fromUtf8("Zexora 123 ABC abc АБВГДЕЁЖЗИЙКЛМНОПРСТУФХЦЧШЩЪЫЬЭЮЯ єіїґ ЄІЇҐ");
            for (QChar c : sample) {
                if (!c.isSpace() && !metrics.inFont(c)) {
                    qWarning() << "AutoTest: missing font glyph" << c;
                    ok = false;
                }
            }
            if (QIcon(":/io.github.felykxzy.ZexoraLauncher.svg").isNull()) {
                qWarning() << "AutoTest: launcher logo unavailable";
                ok = false;
            }
            const auto* brand = window->findChild<QLabel*>(QStringLiteral("zexoraBrandIcon"));
            const auto* title = window->findChild<QLabel*>(QStringLiteral("zexoraLibraryTitle"));
            if (!brand || !brand->isVisible() || brand->pixmap().isNull() || !title || !title->isVisible()) {
                qWarning() << "AutoTest: missing Zexora library branding";
                ok = false;
            }
            const QImage logo = QIcon(":/io.github.felykxzy.ZexoraLauncher.svg").pixmap(256, 256).toImage();
            if (logo.isNull() || logo.pixelColor(128, 72).rgb() != QColor("#ffd27a").rgb() ||
                logo.pixelColor(82, 130).rgb() != QColor("#e0860a").rgb() ||
                logo.pixelColor(173, 130).rgb() != QColor("#ffb020").rgb()) {
                qWarning() << "AutoTest: expected golden cube colors missing";
                ok = false;
            }
            const QColor background = QApplication::palette().color(QPalette::Window);
            if (background != QColor("#0b0e13") && background != QColor("#f4f1ec")) {
                qWarning() << "AutoTest: Zexora theme palette missing";
                ok = false;
            }
            const QPixmap eclipse(QStringLiteral(":/backgrounds/zexora-eclipse.svg"));
            auto* toggle = window->findChild<QAction*>(QStringLiteral("actionCAT"));
            auto* view = window->findChild<QAbstractItemView*>(QStringLiteral("zexoraInstanceView"));
            if (eclipse.isNull() || !toggle || !toggle->isChecked() || !view) {
                qWarning() << "AutoTest: default Eclipse background unavailable";
                ok = false;
            }
            if (view && view->model()) {
                const auto first = view->model()->index(0, 0);
                if (first.data().toString() != QStringLiteral("Horizon (Rust)") ||
                    first.data(Qt::DecorationRole).value<QIcon>().isNull() || !view->visualRect(first).isValid()) {
                    qWarning() << "AutoTest: missing pinned Horizon tile";
                    ok = false;
                }
            }
            ok = zexoraCapture(window, "01-library") && ok;
            if (toggle && toggle->isChecked() && view) {
                const auto before = view->viewport()->grab().toImage();
                toggle->trigger();
                view->viewport()->repaint();
                const auto after = view->viewport()->grab().toImage();
                if (toggle->isChecked() || before.isNull() || after.isNull() || before == after) {
                    qWarning() << "AutoTest: background toggle did not change the rendered library";
                    ok = false;
                }
                ok = zexoraCapture(window, "06-library-background-off") && ok;
                toggle->trigger();
                if (!toggle->isChecked()) {
                    qWarning() << "AutoTest: background could not be restored";
                    ok = false;
                }
            }
            ok = zexoraTestDialog(window, "actionSettings", "PageDialog", "02-settings") && ok;
            ok = zexoraTestDialog(window, "actionManageAccounts", "PageDialog", "03-accounts") && ok;
            ok = zexoraTestDialog(window, "actionAbout", "AboutDialog", "04-about") && ok;
            ok = zexoraTestDialog(window, "actionAddInstance", "NewInstanceDialog", "05-create-instance") && ok;
            ok = zexoraTestDialog(window, "actionZexoraBuilder", "QDialog", "07-builder") && ok;
            ok = zexoraTestDialog(window, "actionZexoraShowcase", "QDialog", "08-showcase") && ok;
            ok = zexoraTestDialog(window, "actionZexoraReport", "QDialog", "09-support-report") && ok;
            qInfo() << "AutoTest result:" << (ok ? "PASS" : "FAIL");
            QCoreApplication::exit(ok ? 0 : 1);
        });
    });
}
