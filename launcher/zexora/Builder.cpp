// SPDX-License-Identifier: GPL-3.0-only
#include "Builder.h"

#include <QCoreApplication>
#include <QHash>
#include <QJsonArray>
#include <QRegularExpression>
#include <QSet>
#include <algorithm>

namespace Zexora::Builder {
namespace {

struct Loader {
    QString name;
    QString uid;
    QString packKey;
};

const QHash<QString, Loader> loaderInfo{
    { "neoforge", { "NeoForge", "net.neoforged", "neoforge" } },
    { "forge", { "Forge", "net.minecraftforge", "forge" } },
    { "fabric", { "Fabric", "net.fabricmc.fabric-loader", "fabric-loader" } },
    { "quilt", { "Quilt", "org.quiltmc.quilt-loader", "quilt-loader" } },
};

struct Failure {
    QString reason;
    bool incompatible = false;
};

QString tr(const char* message)
{
    return QCoreApplication::translate("ZexoraBuilder", message);
}

bool isIdentifier(const QString& value)
{
    static const QRegularExpression pattern(QStringLiteral(R"(\A[A-Za-z0-9][A-Za-z0-9_.+\-]{0,127}\z)"));
    return pattern.match(value).hasMatch();
}

QByteArray compact(const QJsonArray& array)
{
    return QJsonDocument(array).toJson(QJsonDocument::Compact);
}

Result<> validate(const Options& options)
{
    if (!isIdentifier(options.minecraft))
        return std::unexpected(tr("Enter a valid Minecraft version."));
    if (!options.loader.isEmpty() && !loaderInfo.contains(options.loader))
        return std::unexpected(tr("Choose a supported mod loader."));
    if (!options.loaderVersion.isEmpty() && (options.loader.isEmpty() || !isIdentifier(options.loaderVersion)))
        return std::unexpected(tr("Enter a valid version for the selected loader."));
    return {};
}

Result<QString, Failure> chooseVersion(const Options& options, const Loader& loader, const CatalogRequest& request)
{
    const QString mappingsUid = QStringLiteral("net.fabricmc.intermediary");
    if (options.loader == "fabric" || options.loader == "quilt") {
        const auto mappings = request(Source::Metadata, mappingsUid + "/index.json", {});
        if (!mappings)
            return std::unexpected(Failure{ mappings.error() });
        const auto versions = mappings->object().value("versions").toArray();
        if (std::ranges::none_of(versions, [&](const QJsonValue& entry) { return entry.toObject().value("version").toString() == options.minecraft; }))
            return std::unexpected(Failure{ tr("No mappings for Minecraft %1.").arg(options.minecraft), true });
    }

    const auto catalog = request(Source::Metadata, loader.uid + "/index.json", {});
    if (!catalog)
        return std::unexpected(Failure{ catalog.error() });
    QJsonObject best;
    for (const auto& entry : catalog->object().value("versions").toArray()) {
        const auto candidate = entry.toObject();
        const auto version = candidate.value("version").toString();
        if (!isIdentifier(version))
            continue;
        if (options.loaderVersion.isEmpty()) {
            if (candidate.value("type").toString("release") != "release")
                continue;
        } else if (version != options.loaderVersion) {
            continue;
        }
        const auto needs = candidate.value("requires").toArray();
        const bool supported = std::ranges::any_of(needs, [&](const QJsonValue& need) {
            const auto constraint = need.toObject();
            return constraint.value("uid").toString() == "net.minecraft" && constraint.value("equals").toString() == options.minecraft;
        }) || ((options.loader == "fabric" || options.loader == "quilt") &&
               needs == QJsonArray{ QJsonObject{ { "uid", mappingsUid } } });
        if (!supported)
            continue;
        const auto rank = [](const QJsonObject& v) {
            return std::pair(v.value("recommended").toBool(), v.value("releaseTime").toString());
        };
        if (best.isEmpty() || rank(candidate) > rank(best))
            best = candidate;
    }
    if (best.isEmpty()) {
        auto reason = options.loaderVersion.isEmpty()
            ? tr("No loader release supports Minecraft %1.").arg(options.minecraft)
            : tr("Loader version %1 does not support Minecraft %2.").arg(options.loaderVersion, options.minecraft);
        return std::unexpected(Failure{ reason, true });
    }
    return best.value("version").toString();
}

bool matches(const QJsonObject& version, const Options& options)
{
    return version.value("game_versions").toArray().contains(options.minecraft)
        && version.value("loaders").toArray().contains(options.loader);
}

Result<QJsonObject, Failure> packFile(const QJsonObject& version, const QString& name)
{
    const auto files = version.value("files").toArray();
    QList<QJsonObject> preferred;
    for (const auto& entry : files) {
        if (entry.toObject().value("primary").toBool())
            preferred.append(entry.toObject());
    }
    if (preferred.isEmpty() && files.size() == 1)
        preferred.append(files.first().toObject());
    if (preferred.size() != 1)
        return std::unexpected(Failure{ tr("%1 does not have a unique main file.").arg(name), true });

    const auto file = preferred.first();
    const auto filename = file.value("filename").toString();
    static const QRegularExpression jarName(QStringLiteral(R"(\A[A-Za-z0-9][A-Za-z0-9_.+\-]{0,199}\.jar\z)"),
                                             QRegularExpression::CaseInsensitiveOption);
    static const QRegularExpression windowsDevice(QStringLiteral(R"(\A(?:CON|PRN|AUX|NUL|COM[0-9]|LPT[0-9])(?:\.|\z))"),
                                                   QRegularExpression::CaseInsensitiveOption);
    const auto encodedUrl = file.value("url").toString();
    const QUrl url(encodedUrl, QUrl::StrictMode);
    const auto hashes = file.value("hashes").toObject();
    static const QRegularExpression sha1(QStringLiteral(R"(\A[0-9a-fA-F]{40}\z)"));
    static const QRegularExpression sha512(QStringLiteral(R"(\A[0-9a-fA-F]{128}\z)"));
    const auto size = file.value("size").toInteger();
    if (!jarName.match(filename).hasMatch() || windowsDevice.match(filename).hasMatch()
        || !url.isValid() || url.scheme() != "https" || url.authority() != "cdn.modrinth.com"
        || !sha1.match(hashes.value("sha1").toString()).hasMatch() || !sha512.match(hashes.value("sha512").toString()).hasMatch()
        || size <= 0 || size > 512 * 1024 * 1024) {
        return std::unexpected(Failure{ tr("Invalid download or checksum metadata for %1.").arg(name) });
    }
    return QJsonObject{ { "path", "mods/" + filename }, { "hashes", hashes },
                        { "downloads", QJsonArray{ encodedUrl } }, { "fileSize", size } };
}

struct Dependency {
    QString project;
    QString version;
    QString requestedBy;
};

struct Selected {
    QString version;
    QString name;
    QString requestedBy;
};

class Resolver {
  public:
    Resolver(const Options& options, const CatalogRequest& request) : options(options), request(request) {}
    Result<Pack, Failure> build(const QStringList& projects, const Loader& loader, const QString& version);

  private:
    Result<> readProject(const QString& slug);
    Result<QJsonObject, Failure> chooseMod(const Dependency& dependency);
    Result<void, Failure> select(const Dependency& dependency);
    QString nameOf(const QString& project) const { return names.value(project, project); }

    const Options& options;
    const CatalogRequest& request;
    QHash<QString, QString> ids;
    QHash<QString, QString> names;
    QHash<QString, Selected> selected;
    QSet<QString> roots;
    QList<Dependency> conflicts;
    QSet<QString> paths;
    QJsonArray files;
};

Result<> Resolver::readProject(const QString& slug)
{
    if (ids.contains(slug))
        return {};
    const auto project = request(Source::Modrinth, "project/" + slug, {});
    if (!project)
        return std::unexpected(tr("Could not look up %1. %2").arg(slug, project.error()));
    const auto entry = project->object();
    const auto id = entry.value("id").toString();
    if (!isIdentifier(id) || entry.value("project_type").toString() != "mod")
        return std::unexpected(tr("%1 is not a Modrinth mod.").arg(slug));
    ids.insert(slug, id);
    ids.insert(id, id);
    names.insert(id, entry.value("title").toString(slug).left(160));
    return {};
}

Result<QJsonObject, Failure> Resolver::chooseMod(const Dependency& dependency)
{
    if (!dependency.version.isEmpty()) {
        const auto response = request(Source::Modrinth, "version/" + dependency.version, {});
        if (!response)
            return std::unexpected(Failure{ response.error() });
        const auto entry = response->object();
        if (entry.value("id").toString() != dependency.version
            || (!dependency.project.isEmpty() && entry.value("project_id").toString() != dependency.project))
            return std::unexpected(Failure{ tr("Version and project do not match for %1.").arg(nameOf(dependency.project)) });
        return entry;
    }
    const auto response = request(Source::Modrinth, "project/" + dependency.project + "/version",
                                  { { "game_versions", QString::fromUtf8(compact({ options.minecraft })) },
                                    { "loaders", QString::fromUtf8(compact({ options.loader })) } });
    if (!response)
        return std::unexpected(Failure{ tr("Could not read releases for %1. %2").arg(nameOf(dependency.project), response.error()) });
    if (!response->isArray())
        return std::unexpected(Failure{ tr("Invalid version list for %1.").arg(nameOf(dependency.project)) });
    for (const auto& entry : response->array()) {
        const auto version = entry.toObject();
        if (version.value("project_id").toString() == dependency.project
            && version.value("version_type").toString() == "release" && matches(version, options))
            return version;
    }
    auto reason = tr("No release of %1 supports Minecraft %2 with %3.")
                      .arg(nameOf(dependency.project), options.minecraft, loaderName(options.loader));
    if (!dependency.requestedBy.isEmpty())
        reason += QLatin1Char(' ') + tr("Required by %1.").arg(dependency.requestedBy);
    return std::unexpected(Failure{ reason, true });
}

Result<void, Failure> Resolver::select(const Dependency& dependency)
{
    if (dependency.version.isEmpty()) {
        if (selected.contains(dependency.project))
            return {};
        const auto details = readProject(dependency.project);
        if (!details)
            return std::unexpected(Failure{ details.error() });
    }
    const auto choice = chooseMod(dependency);
    if (!choice)
        return std::unexpected(choice.error());
    const auto mod = *choice;
    const auto project = mod.value("project_id").toString();
    const auto version = mod.value("id").toString();
    if (!isIdentifier(project) || !isIdentifier(version))
        return std::unexpected(Failure{ tr("A mod version has invalid identifiers.") });
    const auto details = readProject(project);
    if (!details)
        return std::unexpected(Failure{ details.error() });
    const auto name = nameOf(project);
    if (!matches(mod, options)) {
        return std::unexpected(Failure{ tr("%1 requires %2 (%3), which does not support Minecraft %4 with %5.")
            .arg(dependency.requestedBy, name, version, options.minecraft, loaderName(options.loader)), true });
    }
    if (const auto existing = selected.constFind(project); existing != selected.cend()) {
        if (existing->version != version) {
            return std::unexpected(Failure{ tr("%1 and %2 require different versions of %3 (%4 and %5).")
                .arg(existing->requestedBy, dependency.requestedBy, name, existing->version, version), true });
        }
        return {};
    }
    if (selected.size() >= 100)
        return std::unexpected(Failure{ tr("A pack can contain at most 100 mods including dependencies."), true });

    const auto file = packFile(mod, name);
    if (!file)
        return std::unexpected(file.error());
    const auto path = file->value("path").toString().toCaseFolded();
    if (paths.contains(path))
        return std::unexpected(Failure{ tr("More than one mod uses the file %1.").arg(path), true });
    paths.insert(path);
    files.append(*file);
    selected.insert(project, { version, name, dependency.requestedBy.isEmpty() ? name : dependency.requestedBy });

    QList<Dependency> dependencies;
    for (const auto& entry : mod.value("dependencies").toArray()) {
        const auto dep = entry.toObject();
        const auto kind = dep.value("dependency_type").toString();
        if (kind != "required" && kind != "incompatible")
            continue;
        const auto projectId = dep.value("project_id").toString();
        const auto versionId = dep.value("version_id").toString();
        if ((!projectId.isEmpty() && !isIdentifier(projectId)) || (!versionId.isEmpty() && !isIdentifier(versionId))
            || (projectId.isEmpty() && versionId.isEmpty())) {
            return std::unexpected(Failure{ tr("%1 declares an external or unidentified %2.")
                .arg(name, kind == "required" ? tr("dependency") : tr("conflict")), true });
        }
        if (kind == "incompatible")
            conflicts.append({ projectId, versionId, name });
        else
            dependencies.append({ projectId, versionId, name });
    }
    // Process version-specific requirements first within each release.
    std::stable_partition(dependencies.begin(), dependencies.end(), [](const Dependency& dep) { return !dep.version.isEmpty(); });
    for (const auto& dep : dependencies) {
        const auto result = select(dep);
        if (!result)
            return result;
    }
    return {};
}

Result<Pack, Failure> Resolver::build(const QStringList& projects, const Loader& loader, const QString& version)
{
    for (const auto& slug : projects) {
        const auto result = readProject(slug);
        if (!result)
            return std::unexpected(Failure{ result.error() });
        roots.insert(ids.value(slug));
    }
    for (const auto& slug : projects) {
        const auto result = select({ ids.value(slug), {}, {} });
        if (!result)
            return std::unexpected(result.error());
    }

    QStringList dependencies;
    for (auto it = selected.cbegin(); it != selected.cend(); ++it) {
        for (const auto& conflict : conflicts) {
            if ((!conflict.version.isEmpty() && conflict.version == it->version)
                || (conflict.version.isEmpty() && conflict.project == it.key())) {
                return std::unexpected(Failure{ tr("%1 declares a conflict with %2.").arg(conflict.requestedBy, it->name), true });
            }
        }
        if (!roots.contains(it.key()))
            dependencies.append(it->name);
    }
    dependencies.sort(Qt::CaseInsensitive);
    const QString packName = QStringLiteral("Zexora Builder (%1 %2)").arg(loader.name, version);
    QJsonObject manifest{ { "formatVersion", 1 }, { "game", "minecraft" }, { "versionId", "1.0.0" },
                          { "name", packName }, { "files", files },
                          { "dependencies", QJsonObject{ { "minecraft", options.minecraft }, { loader.packKey, version } } } };
    return Pack{ manifest, loader.name, version, dependencies };
}

}

const PinnedPack& pinnedPack()
{
    static const QStringList core{ "fabric-api", "sodium", "lithium", "ferrite-core", "entityculling", "immediatelyfast", "modernfix" };
    static const QStringList full = core + QStringList{ "moreculling", "krypton", "dynamic-fps", "sodium-extra", "reeses-sodium-options" };
    static const PinnedPack pack{ QStringLiteral("Zexora Pack"), QStringLiteral("1.21.4"), QStringLiteral("fabric"),
                                  { full, core, QStringList{ "fabric-api", "sodium", "lithium" } } };
    return pack;
}

const QStringList& loaders()
{
    static const QStringList order{ "neoforge", "forge", "fabric", "quilt" };
    return order;
}

QString loaderName(const QString& loader)
{
    return loaderInfo.value(loader).name;
}

Result<QList<Mod>> search(const QString& query, const Options& options, const CatalogRequest& request)
{
    TRY(validate(options));
    if (query.trimmed().isEmpty() || query.size() > 128)
        return std::unexpected(tr("Enter a mod name of up to 128 characters."));
    QJsonArray categories;
    for (const auto& loader : options.loader.isEmpty() ? loaders() : QStringList{ options.loader })
        categories.append("categories:" + loader);
    const QJsonArray facets{ QJsonArray{ "project_type:mod" }, QJsonArray{ "versions:" + options.minecraft }, categories };
    TRY_INTO(const auto response, request(Source::Modrinth, "search",
        { { "query", query }, { "facets", QString::fromUtf8(compact(facets)) }, { "limit", "20" } }));
    if (!response.object().value("hits").isArray())
        return std::unexpected(tr("Modrinth returned an invalid search result."));

    QList<Mod> result;
    for (const auto& item : response.object().value("hits").toArray()) {
        const auto hit = item.toObject();
        const auto slug = hit.value("slug").toString();
        if (isIdentifier(slug))
            result.append({ slug, hit.value("title").toString(slug).left(160), hit.value("description").toString().left(350) });
    }
    return result;
}

Result<QList<Mod>> suggest(const QString& description, const Options& options, Planner planner, const QString& model,
                          const CatalogRequest& catalog, const PlanRequest& request)
{
    TRY(validate(options));
    if (description.trimmed().isEmpty() || description.size() > 1500)
        return std::unexpected(tr("Enter a description of up to 1500 characters."));
    if (options.suggestedMods < 1 || options.suggestedMods > maxSuggestedMods)
        return std::unexpected(tr("Choose a mod limit between 1 and %1.").arg(maxSuggestedMods));

    const QString loader = options.loader.isEmpty() ? QStringLiteral("auto") : options.loader;
    QJsonDocument response;
    QString content;
    if (planner == Planner::Cloud) {
        const QJsonObject payload{ { "wish", description }, { "minecraft", options.minecraft }, { "loader", loader }, { "want", options.suggestedMods } };
        TRY_INTO(response, request(QUrl("https://zexora-shared-ai.stasikyarosh2000.workers.dev/v1/mods"),
                                   QJsonDocument(payload).toJson(QJsonDocument::Compact)));
        const auto choices = response.object().value("choices").toArray();
        if (!choices.isEmpty())
            content = choices.first().toObject().value("message").toObject().value("content").toString();
    } else {
        static const QRegularExpression modelName(QStringLiteral(R"(\A[A-Za-z0-9][A-Za-z0-9_.:\-]{0,127}\z)"));
        if (!modelName.match(model).hasMatch() || model.contains("cloud", Qt::CaseInsensitive))
            return std::unexpected(tr("Enter the name of an installed Ollama model."));
        TRY_INTO(const auto tags, request(QUrl("http://127.0.0.1:11434/api/tags"), {}));
        const auto installed = tags.object().value("models").toArray();
        if (std::ranges::none_of(installed, [&](const QJsonValue& entry) {
                const auto candidate = entry.toObject();
                return candidate.value("name").toString() == model && candidate.value("size").toInteger() > 0
                    && !candidate.value("digest").toString().isEmpty()
                    && candidate.value("remote_host").toString().isEmpty() && candidate.value("remote_model").toString().isEmpty();
            })) {
            return std::unexpected(tr("The Ollama model is not installed locally."));
        }
        const QJsonArray messages{
            QJsonObject{ { "role", "system" },
                         { "content", QStringLiteral("Suggest up to %1 Minecraft Java mod project names. Return a JSON object with a mods array of names.")
                                          .arg(options.suggestedMods) } },
            QJsonObject{ { "role", "user" }, { "content", QStringLiteral("Minecraft %1, loader %2. %3").arg(options.minecraft, loader, description) } }
        };
        const QJsonObject payload{ { "model", model }, { "stream", false }, { "format", "json" }, { "messages", messages },
                                   { "options", QJsonObject{ { "temperature", 0.2 }, { "num_predict", 700 } } } };
        TRY_INTO(response, request(QUrl("http://127.0.0.1:11434/api/chat"), QJsonDocument(payload).toJson(QJsonDocument::Compact)));
        content = response.object().value("message").toObject().value("content").toString();
    }

    const auto list = QJsonDocument::fromJson(content.toUtf8()).object().value("mods");
    if (!list.isArray() || list.toArray().size() > maxSuggestedMods)
        return std::unexpected(tr("AI returned an invalid mod list."));
    QList<Mod> result;
    QSet<QString> seen;
    for (const auto& item : list.toArray()) {
        const auto name = item.toString().trimmed();
        if (name.isEmpty() || name.size() > 60)
            continue;
        TRY_INTO(auto matches, search(name, options, catalog));
        matches.removeIf([&](const Mod& mod) {
            return name.compare(mod.title, Qt::CaseInsensitive) != 0 && name.compare(mod.slug, Qt::CaseInsensitive) != 0;
        });
        if (matches.size() == 1 && !seen.contains(matches.first().slug)) {
            seen.insert(matches.first().slug);
            result.append(matches.first());
            if (result.size() == options.suggestedMods)
                break;
        }
    }
    if (result.isEmpty())
        return std::unexpected(tr("No recommended mods matched the catalog for these settings."));
    return result;
}

// Cache only successful responses, and only during this installation.
static CatalogRequest cachedCatalog(const CatalogRequest& request)
{
    return [request, cached = QHash<QString, QJsonDocument>{}](Source source, const QString& path, const QUrlQuery& query) mutable -> Result<QJsonDocument> {
        const auto key = QString::number(static_cast<int>(source)) + ':' + path + '?' + query.query(QUrl::FullyEncoded);
        if (auto found = cached.constFind(key); found != cached.constEnd())
            return *found;
        auto response = request(source, path, query);
        if (response)
            cached.insert(key, *response);
        return response;
    };
}

static Result<Pack> resolveAttempt(const QStringList& projects, const Options& options, const CatalogRequest& cache, bool& incompatible)
{
    incompatible = false;
    TRY(validate(options));
    if (projects.isEmpty() || projects.size() > 100 || !std::ranges::all_of(projects, isIdentifier))
        return std::unexpected(tr("Select between 1 and 100 valid Modrinth projects."));
    QStringList failures;
    for (const auto& loader : options.loader.isEmpty() ? loaders() : QStringList{ options.loader }) {
        const Options chosen{ options.minecraft, loader, options.loaderVersion };
        const auto& info = loaderInfo[loader];
        const auto version = chooseVersion(chosen, info, cache);
        if (!version) {
            if (!version.error().incompatible)
                return std::unexpected(version.error().reason);
            failures.append(info.name + ": " + version.error().reason);
            continue;
        }
        const auto pack = Resolver(chosen, cache).build(projects, info, *version);
        if (pack)
            return *pack;
        if (!pack.error().incompatible)
            return std::unexpected(pack.error().reason);
        failures.append(info.name + ": " + pack.error().reason);
    }
    incompatible = true;
    return std::unexpected(failures.join('\n'));
}

Result<Pack> resolve(const QStringList& projects, const Options& options, const CatalogRequest& request)
{
    bool incompatible;
    return resolveAttempt(projects, options, cachedCatalog(request), incompatible);
}

Result<ResolvedPreset> resolvePreset(const PinnedPack& preset, const CatalogRequest& request)
{
    const auto catalog = cachedCatalog(request);
    QStringList failures;
    for (const auto& mods : preset.attempts) {
        bool incompatible;
        auto result = resolveAttempt(mods, { preset.minecraft, preset.loader, {} }, catalog, incompatible);
        if (result) {
            result->manifest.insert(QStringLiteral("name"), preset.name);
            return ResolvedPreset{ *result, mods };
        }
        if (!incompatible)
            return std::unexpected(result.error());
        failures.append(result.error());
    }
    return std::unexpected(failures.isEmpty() ? tr("Empty pack preset.") : failures.join('\n'));
}

}
