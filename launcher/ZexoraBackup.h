// SPDX-License-Identifier: GPL-3.0-only
#pragma once
#include <QDateTime>
#include <QDir>
#include <QDirIterator>
#include <QFile>
#include <QFileInfo>
#include <QTemporaryDir>
#include <QUuid>
#include <QSet>
#include <QCryptographicHash>
#include "settings/INIFile.h"

inline bool zexoraSafeCopyEntry(const QString& root, const QFileInfo& info, QSet<QString>& seen)
{
    const auto rel = QDir(root).relativeFilePath(info.absoluteFilePath());
    auto canonical = info.canonicalFilePath();
    auto prefix = QDir::fromNativeSeparators(root) + '/';
    canonical = QDir::fromNativeSeparators(canonical);
#if defined(Q_OS_WIN) || defined(Q_OS_MACOS)
    canonical = canonical.toCaseFolded();
    prefix = prefix.toCaseFolded();
#endif
    if (info.isSymLink() || info.isJunction() || (!info.isFile() && !info.isDir())
        || !canonical.startsWith(prefix) || seen.contains(rel.toCaseFolded()))
        return false;
    seen.insert(rel.toCaseFolded());
    return true;
}

inline bool zexoraCopyVerified(const QFileInfo& info, const QString& target)
{
    const auto path = info.absoluteFilePath();
    if (!QDir().mkpath(QFileInfo(target).absolutePath()) || !QFile::copy(path, target))
        return false;
    QFile source(path), copy(target);
    if (!source.open(QIODevice::ReadOnly) || !copy.open(QIODevice::ReadOnly))
        return false;
    QCryptographicHash a(QCryptographicHash::Sha256), b(QCryptographicHash::Sha256);
    return a.addData(&source) && b.addData(&copy) && a.result() == b.result()
        && QFileInfo(target).size() == info.size() && QFileInfo(path).size() == info.size()
        && QFileInfo(path).lastModified() == info.lastModified();
}
inline bool zexoraBackupInstance(const QString& instanceRoot, QString& result, QString& error)
{
    const QFileInfo source(instanceRoot);
    const auto canonical = source.canonicalFilePath();
    if (canonical.isEmpty() || !source.isDir() || source.isSymLink() || source.isJunction()) {
        error = QStringLiteral("Invalid instance directory");
        return false;
    }
    const QDir src(canonical);
    if (source.fileName().startsWith(".zexora-") || !QFileInfo(src.filePath("instance.cfg")).isFile()
        || !QFileInfo(src.filePath("mmc-pack.json")).isFile()) {
        error = QStringLiteral("Invalid instance metadata");
        return false;
    }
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
    QSet<QString> seen;
    QDirIterator files(canonical, QDir::AllEntries | QDir::Hidden | QDir::System | QDir::NoDotAndDotDot,
                       QDirIterator::Subdirectories);
    while (files.hasNext()) {
        const auto path = files.next();
        const auto info = files.fileInfo();
        const auto rel = src.relativeFilePath(path);
        const auto target = dest.absoluteFilePath(rel);
        if (!zexoraSafeCopyEntry(canonical, info, seen)) {
            error = QStringLiteral("Unsafe entry: ") + rel;
            return false;
        }
        if (info.isDir()) {
            if (!dest.mkpath(rel)) {
                error = QStringLiteral("Cannot create directory: ") + rel;
                return false;
            }
        } else if (!zexoraCopyVerified(info, target)) {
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
    staging.setAutoRemove(false);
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
    QSet<QString> seen;
    QDirIterator files(canonical, QDir::AllEntries | QDir::Hidden | QDir::System | QDir::NoDotAndDotDot,
                       QDirIterator::Subdirectories);
    while (files.hasNext()) {
        const auto path = files.next();
        const auto info = files.fileInfo();
        const auto rel = src.relativeFilePath(path);
        const auto target = dest.absoluteFilePath(rel);
        if (!zexoraSafeCopyEntry(canonical, info, seen)) {
            error = QStringLiteral("Unsafe snapshot entry: ") + rel;
            return false;
        }
        if (info.isDir()) {
            if (!dest.mkpath(rel)) {
                error = QStringLiteral("Cannot create directory: ") + rel;
                return false;
            }
        } else if (!zexoraCopyVerified(info, target)) {
            error = QStringLiteral("Copy failed or snapshot changed: ") + rel;
            return false;
        }
    }
    INIFile config;
    const auto configPath = dest.filePath("instance.cfg");
    if (!config.loadFile(configPath)) {
        error = QStringLiteral("Cannot read restored instance settings");
        return false;
    }
    config.remove("uuid");
    config.remove("linkedInstances");
    config.remove("shortcuts");
    if (!config.saveFile(configPath)) {
        error = QStringLiteral("Cannot write restored instance settings");
        return false;
    }
    const auto finalPath = instances.absoluteFilePath("restored-" + QUuid::createUuid().toString(QUuid::WithoutBraces));
    if (QFileInfo::exists(finalPath) || !QDir().rename(staging.path(), finalPath)) {
        error = QStringLiteral("Cannot finalize restored instance");
        return false;
    }
    staging.setAutoRemove(false);
    result = finalPath;
    return true;
}
