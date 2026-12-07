// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include <QStringList>

namespace Zexora {

struct Diagnostic {
    QString signature;
    QString advice;
};

QList<Diagnostic> diagnoseLog(const QString& log);
QString reportLogEvents(const QString& log);

}

class QWidget;
class MinecraftInstance;

void zexoraDoctor(QWidget* parent, MinecraftInstance* instance);
void zexoraSupportReport(QWidget* parent, MinecraftInstance* instance);
