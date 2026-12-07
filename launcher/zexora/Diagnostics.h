// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include <QStringList>

namespace Zexora {

struct Diagnostic {
    QString signature;
    QString advice;
    QStringList details;
};

QList<Diagnostic> diagnoseLog(const QString& log);
// Mod names or ids that the log reports as missing dependencies (at most 8, sorted, without duplicates).
QStringList missingMods(const QString& log);
// Mod ids named in "Mixin apply for mod X failed" lines (at most 8, sorted, without duplicates).
QStringList mixinMods(const QString& log);
// Heap size in MiB that leaves room for the system, or 0 when the RAM size is unknown.
int recommendedHeapMiB(quint64 totalRamMiB);
QString reportLogEvents(const QString& log);

}

class QWidget;
class MinecraftInstance;

void zexoraDoctor(QWidget* parent, MinecraftInstance* instance);
void zexoraSupportReport(QWidget* parent, MinecraftInstance* instance);
