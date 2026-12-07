// SPDX-License-Identifier: GPL-3.0-only
#pragma once
#include "ZexoraStrings.h"
#include "ZexoraBackup.h"
#include "BaseInstance.h"
#include <QDialog>
#include <QFutureWatcher>
#include <QLabel>
#include <QMessageBox>
#include <QProgressBar>
#include <QVBoxLayout>
#include <QtConcurrent/QtConcurrentRun>
#include <utility>
struct ZexoraFileResult {
    bool ok = false;
    QString path;
    QString error;
};
class ZexoraFileProgress final : public QDialog {
public:
    explicit ZexoraFileProgress(QWidget* parent) : QDialog(parent) {
        setWindowTitle(QStringLiteral("Zexora"));
        setWindowFlags(Qt::Dialog | Qt::CustomizeWindowHint | Qt::WindowTitleHint);
        setWindowModality(Qt::ApplicationModal);
        auto* layout = new QVBoxLayout(this);
        layout->addWidget(new QLabel(zexoraText("Working with instance files. Do not close the launcher.",
            "Обработка файлов сборки. Не закрывайте лаунчер.",
            "Обробка файлів збірки. Не закривайте лаунчер."), this));
        auto* bar = new QProgressBar(this);
        bar->setRange(0, 0);
        layout->addWidget(bar);
    }
    void reject() override {}
};
template<class Work>
inline ZexoraFileResult zexoraFileOperation(QWidget* parent, Work work) {
    ZexoraFileProgress dialog(parent);
    QFutureWatcher<ZexoraFileResult> watcher;
    QObject::connect(&watcher, &QFutureWatcher<ZexoraFileResult>::finished, &dialog, &QDialog::accept);
    auto future = QtConcurrent::run(std::move(work));
    watcher.setFuture(future);
    if (!future.isFinished())
        dialog.exec();
    future.waitForFinished();
    return future.result();
}

inline bool zexoraBackupBeforeUpdate(QWidget* parent, const BaseInstance& instance)
{
    const QString title = zexoraText("Update backup", "Копия перед обновлением", "Копія перед оновленням");
    if (instance.isRunning()) {
        QMessageBox::information(parent, title,
            zexoraText("Stop the game before updating this instance.", "Закрой игру перед обновлением этой сборки.",
                       "Закрий гру перед оновленням цієї збірки."));
        return false;
    }
    const auto source = instance.instanceRoot();
    const auto result = zexoraFileOperation(parent, [source] {
        ZexoraFileResult result;
        result.ok = zexoraBackupInstance(source, result.path, result.error);
        return result;
    });
    if (!result.ok) {
        QMessageBox box(QMessageBox::Warning, title,
            zexoraText("Could not create a backup. Continue updating?", "Не удалось создать копию. Продолжить обновление?",
                       "Не вдалося створити копію. Продовжити оновлення?") + '\n' + result.error,
            QMessageBox::Yes | QMessageBox::Cancel, parent);
        box.setTextFormat(Qt::PlainText);
        box.setDefaultButton(QMessageBox::Cancel);
        return box.exec() == QMessageBox::Yes;
    }
    return result.ok;
}
