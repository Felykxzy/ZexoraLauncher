// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include <QByteArray>
#include <QString>

class QWidget;

bool zexoraCanInstallWindowsUpdate();
void zexoraInstallWindowsUpdate(QWidget* parent, const QString& tag, const QString& filename, qint64 size, const QByteArray& githubDigest);
