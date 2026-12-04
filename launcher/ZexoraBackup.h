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
    if (canonical.isEmpty() || !source.isDir() || source.isSymLink() || source.isJunction()) {
        error = QStringLiteral("Invalid instance directory");
        return false;
    }
    const QDir src(canonical);
    QDir parent(src.absoluteFilePath(".."));
    const QString backupRoot = parent.absoluteFilePath(".zexora-backups");
    if (QFileInfo(backupRoot).isSymLink() || QFileInfo(backupRoot).isJunction() || !parent.mkpath(".zexora-backups")) {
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
        if (info.isSymLink() || info.isJunction() || (!info.isDir() && !info.isFile())) {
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

inline bool zexoraRestoreBackup(const QString& instancesRoot, const QString& snapshot, QString& result, QString& error)
{
    const QFileInfo base(instancesRoot);
    const QDir instances(base.canonicalFilePath());
    const QFileInfo backupRoot(instances.absoluteFilePath(".zexora-backups"));
    const QFileInfo source(snapshot);
    const auto canonical = source.canonicalFilePath();
    if (base.canonicalFilePath().isEmpty() || !base.isDir() || base.isSymLink() || base.isJunction()
        || backupRoot.isSymLink() || backupRoot.isJunction() || !backupRoot.isDir()
        || canonical.isEmpty() || !source.isDir() || source.isSymLink() || source.isJunction()
        || source.fileName().startsWith(".")
        || QFileInfo(canonical).absolutePath() != backupRoot.canonicalFilePath()
        || !QFileInfo(QDir(canonical).filePath("instance.cfg")).isFile()
        || !QFileInfo(QDir(canonical).filePath("mmc-pack.json")).isFile()) {
        error = QStringLiteral("Invalid snapshot directory");
        return false;
    }
    QTemporaryDir staging(instances.absoluteFilePath(".zexora-restore-XXXXXX"));
    if (!staging.isValid()) {
        error = QStringLiteral("Cannot create restore staging directory");
        return false;
    }
    const QDir src(canonical);
    QDir dest(staging.path());
    QDirIterator files(canonical, QDir::AllEntries | QDir::Hidden | QDir::System | QDir::NoDotAndDotDot,
                       QDirIterator::Subdirectories);
    while (files.hasNext()) {
        const auto path = files.next();
        const auto info = files.fileInfo();
        const auto rel = src.relativeFilePath(path);
        const auto target = dest.absoluteFilePath(rel);
        if (info.isSymLink() || info.isJunction() || (!info.isDir() && !info.isFile())) {
            error = QStringLiteral("Unsafe snapshot entry: ") + rel;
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
            error = QStringLiteral("Copy failed or snapshot changed: ") + rel;
            return false;
        }
    }
    const auto finalPath = instances.absoluteFilePath("restored-" + QUuid::createUuid().toString(QUuid::WithoutBraces));
    if (QFileInfo::exists(finalPath) || !QDir().rename(staging.path(), finalPath)) {
        error = QStringLiteral("Cannot finalize restored instance");
        return false;
    }
    result = finalPath;
    return true;
}
