// SPDX-License-Identifier: GPL-3.0-only
#pragma once
#include <QDateTime>
#include <QDir>
#include <QDirIterator>
#include <QFile>
#include <QFileInfo>
#include <QTemporaryDir>
#include <QUuid>
inline bool zexoraBackupInstance(const QString& instanceRoot, QString& result, QString& error)
{
    const QFileInfo source(instanceRoot);
    const auto canonical = source.canonicalFilePath();
    if (canonical.isEmpty() || !source.isDir() || source.isSymLink()) {
        error = QStringLiteral("Invalid instance directory");
        return false;
    }
    const QDir src(canonical);
    QDir parent(src.absoluteFilePath(".."));
    const QString backupRoot = parent.absoluteFilePath(".zexora-backups");
    if (QFileInfo(backupRoot).isSymLink() || !parent.mkpath(".zexora-backups")) {
        error = QStringLiteral("Cannot create backup directory");
        return false;
    }
    QTemporaryDir staging(QDir(backupRoot).absoluteFilePath(".incomplete-XXXXXX"));
    if (!staging.isValid()) {
        error = QStringLiteral("Cannot create backup staging directory");
        return false;
    }
    QDir dest(staging.path());
    QDirIterator files(canonical, QDir::AllEntries | QDir::Hidden | QDir::System | QDir::NoDotAndDotDot,
                       QDirIterator::Subdirectories);
    while (files.hasNext()) {
        const auto path = files.next();
        const auto info = files.fileInfo();
        const auto rel = src.relativeFilePath(path);
        const auto target = dest.absoluteFilePath(rel);
        if (info.isSymLink() || (!info.isDir() && !info.isFile())) {
            error = QStringLiteral("Unsafe entry: ") + rel;
            return false;
        }
        if (info.isDir()) {
            if (!dest.mkpath(rel)) {
                error = QStringLiteral("Cannot create directory: ") + rel;
                return false;
            }
        } else if (!QDir().mkpath(QFileInfo(target).absolutePath()) || !QFile::copy(path, target)
                   || QFileInfo(target).size() != info.size() || QFileInfo(path).size() != info.size()
                   || QFileInfo(path).lastModified() != info.lastModified()) {
            error = QStringLiteral("Copy failed or source changed: ") + rel;
            return false;
        }
    }
    const auto name = source.fileName() + "-" + QDateTime::currentDateTimeUtc().toString("yyyyMMdd-HHmmss")
        + "-" + QUuid::createUuid().toString(QUuid::WithoutBraces);
    const auto finalPath = QDir(backupRoot).absoluteFilePath(name);
    if (!QDir().rename(staging.path(), finalPath)) {
        error = QStringLiteral("Cannot finalize backup");
        return false;
    }
    result = finalPath;
    return true;
}
