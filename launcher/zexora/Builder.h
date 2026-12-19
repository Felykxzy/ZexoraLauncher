// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include <QJsonDocument>
#include <QJsonObject>
#include <QStringList>
#include <QUrl>
#include <QUrlQuery>
#include <functional>

#include "Result.h"

namespace Zexora::Builder {

inline constexpr int maxSuggestedMods = 20;

struct Mod {
    QString slug;
    QString title;
    QString description;
};

struct Options {
    QString minecraft;
    QString loader; // Empty means automatic.
    QString loaderVersion;
    int suggestedMods = 8;
};

struct Pack {
    QJsonObject manifest;
    QString loader;
    QString version;
    QStringList dependencies;
};

enum class Source { Modrinth, Metadata };
enum class Planner { Cloud, Local };

using CatalogRequest = std::function<Result<QJsonDocument>(Source, const QString&, const QUrlQuery&)>;
using PlanRequest = std::function<Result<QJsonDocument>(const QUrl&, const QByteArray&)>;

// The built-in Zexora pack: fixed Minecraft version, loader and mod list.
// `attempts` go from the full list to a smaller safe one; the first that resolves wins.
struct PinnedPack {
    QString name;
    QString minecraft;
    QString loader;
    QList<QStringList> attempts;
};

struct ResolvedPreset {
    Pack pack;
    QStringList projects;
};

const PinnedPack& pinnedPack();
Result<ResolvedPreset> resolvePreset(const PinnedPack& preset, const CatalogRequest& request);
const QStringList& loaders();
QString loaderName(const QString& loader);
Result<QList<Mod>> search(const QString& query, const Options& options, const CatalogRequest& request);
Result<QList<Mod>> suggest(const QString& description, const Options& options, Planner planner, const QString& model,
                          const CatalogRequest& catalog, const PlanRequest& request);
Result<Pack> resolve(const QStringList& projects, const Options& options, const CatalogRequest& request);

}
