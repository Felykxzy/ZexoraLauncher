// SPDX-License-Identifier: GPL-3.0-only
#pragma once
#include "ZexoraFileTasks.h"
#include <QDateTime>
#include <QDir>
#include <QDirIterator>
#include <QFile>
#include <QFileInfo>
#include <QHash>
#include <QJsonArray>
#include <QJsonDocument>
#include <QJsonObject>
#include <QRegularExpression>
#include <QSaveFile>
#include <QSet>
#include <QTemporaryDir>
#include <QUuid>
#include <QFileDialog>
#include <QInputDialog>
#include <QLineEdit>
#include <QMessageBox>
inline bool zexoraLegacyContains(QString root, QString child) {
    if (root.isEmpty() || child.isEmpty()) return false;
    root = QDir::fromNativeSeparators(root);
    child = QDir::fromNativeSeparators(child);
#if defined(Q_OS_WIN) || defined(Q_OS_MACOS)
    root = root.toCaseFolded();
    child = child.toCaseFolded();
#endif
    return root == child || child.startsWith(root.endsWith('/') ? root : root + '/');
}
inline bool zexoraLegacyWrite(const QString& path, const QByteArray& data) {
    QSaveFile file(path);
    return file.open(QIODevice::WriteOnly) && file.write(data) == data.size() && file.commit();
}
inline ZexoraFileResult zexoraConvertLegacy(const QString& sourcePath, const QString& instancesPath, const QString& overrideVersion = {}) {
    const QFileInfo source(sourcePath), base(instancesPath);
    const auto canonical = source.canonicalFilePath(), root = base.canonicalFilePath();
    if (canonical.isEmpty() || root.isEmpty() || !source.isDir() || !base.isDir()
        || source.isSymLink() || source.isJunction() || base.isSymLink() || base.isJunction()
        || zexoraLegacyContains(canonical, root) || zexoraLegacyContains(root, canonical))
        return {false, {}, QStringLiteral("Invalid or overlapping instance directories")};
    const QDir src(canonical);
    const QFileInfo gameInfo(src.filePath("minecraft")), metaInfo(src.filePath("instance.json"));
    if (!gameInfo.isDir() || gameInfo.isSymLink() || gameInfo.isJunction()
        || !metaInfo.isFile() || metaInfo.isSymLink() || metaInfo.isJunction() || metaInfo.size() > 1024*1024)
        return {false, {}, QStringLiteral("Invalid legacy metadata or game directory")};
    QFile meta(metaInfo.absoluteFilePath());
    if (!meta.open(QIODevice::ReadOnly)) return {false, {}, QStringLiteral("Cannot read instance.json")};
    QJsonParseError parse;
    const auto doc = QJsonDocument::fromJson(meta.read(1024*1024+1), &parse);
    if (parse.error != QJsonParseError::NoError || !doc.isObject())
        return {false, {}, QStringLiteral("Invalid instance.json")};
    const auto obj = doc.object();
    const auto mc = obj.value("mc").toString(), loader = obj.value("loader").toString("vanilla");
    const QRegularExpression version(QStringLiteral("\\A[A-Za-z0-9][A-Za-z0-9._+\\-]{0,127}\\z"));
    if (!version.match(mc).hasMatch()) return {false, {}, QStringLiteral("Invalid Minecraft version")};
    const QHash<QString,QString> loaders{{"fabric","net.fabricmc.fabric-loader"},{"forge","net.minecraftforge"},
        {"neoforge","net.neoforged"},{"quilt","org.quiltmc.quilt-loader"}};
    QJsonArray components{QJsonObject{{"uid","net.minecraft"},{"version",mc},{"important",true}}};
    if (loader != "vanilla") {
        const auto lv = overrideVersion.isEmpty() ? obj.value("loader_version").toString() : overrideVersion;
        if (!loaders.contains(loader) || !version.match(lv).hasMatch())
            return {false, {}, QStringLiteral("Specify an exact supported loader version")};
        components.append(QJsonObject{{"uid",loaders.value(loader)},{"version",lv}});
    }
    QTemporaryDir stage(QDir(root).filePath(".zexora-migrate-XXXXXX"));
    if (!stage.isValid()) return {false, {}, QStringLiteral("Cannot create migration staging directory")};
    const QDir out(stage.path()), game(gameInfo.canonicalFilePath());
    const QStringList dirs{"mods","config","defaultconfigs","saves","resourcepacks","shaderpacks","screenshots"};
    const QStringList files{"options.txt","optionsof.txt","servers.dat"};
    QSet<QString> seen;
    QString error;
    auto copy = [&](const QFileInfo& info) {
        const auto rel = game.relativeFilePath(info.absoluteFilePath()), key = rel.toCaseFolded();
        if (info.isSymLink() || info.isJunction() || (!info.isDir() && !info.isFile())
            || !zexoraLegacyContains(game.absolutePath(),info.canonicalFilePath()) || seen.contains(key)) {
            error = QStringLiteral("Unsafe entry or path collision: ") + rel;
            return false;
        }
        seen.insert(key);
        const auto target = out.filePath("minecraft/" + rel);
        if (info.isDir()) {
            if (QDir().mkpath(target)) return true;
        } else if (QDir().mkpath(QFileInfo(target).absolutePath()) && QFile::copy(info.absoluteFilePath(),target)
            && QFileInfo(target).size()==info.size() && QFileInfo(info.absoluteFilePath()).size()==info.size()
            && QFileInfo(info.absoluteFilePath()).lastModified()==info.lastModified()) return true;
        error = QStringLiteral("Copy failed or source changed: ") + rel;
        return false;
    };
    for (const auto& top : dirs + files) {
        const QFileInfo info(game.filePath(top));
        if (!info.exists() && !info.isSymLink() && !info.isJunction()) continue;
        if ((dirs.contains(top) && !info.isDir()) || (files.contains(top) && !info.isFile()))
            return {false, {}, QStringLiteral("Unexpected legacy entry type: ") + top};
        if (!copy(info)) return {false, {}, error};
        if (info.isDir()) {
            QDirIterator it(info.absoluteFilePath(), QDir::AllEntries|QDir::Hidden|QDir::System|QDir::NoDotAndDotDot,
                QDirIterator::Subdirectories);
            while (it.hasNext()) {
                it.next();
                if (!copy(it.fileInfo())) return {false, {}, error};
            }
        }
    }
    if (!out.mkpath("minecraft")
        || !zexoraLegacyWrite(out.filePath("mmc-pack.json"),QJsonDocument(QJsonObject{{"formatVersion",1},{"components",components}}).toJson())
        || !zexoraLegacyWrite(out.filePath("instance.cfg"),"[General]\nConfigVersion=1.3\nInstanceType=OneSix\nname=Imported Zexora 2.x\niconKey=default\n"))
        return {false, {}, QStringLiteral("Cannot write instance metadata")};
    const auto dest = QDir(root).filePath("imported-"+QUuid::createUuid().toString(QUuid::WithoutBraces));
    if (QFileInfo::exists(dest) || !QDir().rename(stage.path(),dest))
        return {false, {}, QStringLiteral("Cannot finalize migration")};
    return {true,dest,{}};
}
inline QString zexoraMigrateLegacy(QWidget* parent,const QString& instances) {
    const auto source=QFileDialog::getExistingDirectory(parent,zexoraText("Select a closed Zexora 2.x instance",
        "Выберите закрытую сборку Zexora 2.x","Виберіть закриту збірку Zexora 2.x"));
    if (source.isEmpty()) return {};
    if (QMessageBox::question(parent,QStringLiteral("Zexora"),zexoraText("Close the old launcher and game. Import a separate copy?",
        "Закройте старый лаунчер и игру. Импортировать отдельную копию?","Закрийте старий лаунчер і гру. Імпортувати окрему копію?"))!=QMessageBox::Yes) return {};
    bool ok=false;
    const auto lv=QInputDialog::getText(parent,QStringLiteral("Zexora"),zexoraText("Loader version override (leave blank if saved)",
        "Версия загрузчика (пусто, если сохранена)","Версія завантажувача (порожньо, якщо збережена)"),QLineEdit::Normal,QString(),&ok).trimmed();
    if (!ok) return {};
    const auto result=zexoraFileOperation(parent,[source,instances,lv]{return zexoraConvertLegacy(source,instances,lv);});
    if (!result.ok) {
        QMessageBox box(QMessageBox::Warning,QStringLiteral("Zexora"),zexoraText("Migration failed:","Ошибка миграции:","Помилка міграції:")+QStringLiteral("\n")+result.error,QMessageBox::Ok,parent);
        box.setTextFormat(Qt::PlainText); box.exec(); return {};
    }
    return result.path;
}
