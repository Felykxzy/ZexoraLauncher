// SPDX-License-Identifier: GPL-3.0-only
#pragma once
#include "ZexoraStrings.h"
#include <QDialog>
#include <QFutureWatcher>
#include <QLabel>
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
