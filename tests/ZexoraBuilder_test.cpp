// SPDX-License-Identifier: GPL-3.0-only
#include <QtTest>

#include <QJsonArray>
#include <QSet>
#include "zexora/Builder.h"
#include "zexora/Diagnostics.h"
#include "zexora/ReleaseDigest.h"

using namespace Zexora::Builder;

namespace {
QJsonObject version(const QString& id, const QStringList& loaderList, const QJsonArray& dependencies = {})
{
    const QJsonObject file{ { "filename", id + ".jar" },
        { "url", "https://cdn.modrinth.com/data/example/versions/1/" + id + ".jar" },
        { "hashes", QJsonObject{ { "sha1", QString(40, 'a') }, { "sha512", QString(128, 'b') } } },
        { "size", 150 }, { "primary", true } };
    return { { "id", id + "1" }, { "project_id", id }, { "version_type", "release" },
             { "game_versions", QJsonArray{ "1.21.1" } }, { "loaders", QJsonArray::fromStringList(loaderList) },
             { "files", QJsonArray{ file } }, { "dependencies", dependencies } };
}

struct Catalog {
    QJsonObject a = version("a", { "neoforge", "fabric" }, QJsonArray{ QJsonObject{ { "project_id", "b" }, { "dependency_type", "required" } } });
    QJsonObject b = version("b", { "fabric" });
    QJsonArray hits{ QJsonObject{ { "slug", "a" }, { "title", "Mod A" }, { "description", "Improves rendering." } } };

    CatalogRequest callback()
    {
        return [this](Source source, const QString& path, const QUrlQuery& query) -> Result<QJsonDocument> {
            if (source == Source::Metadata) {
                QJsonObject item{ { "version", "0.2.0" }, { "type", "release" }, { "releaseTime", "2026-01-01" } };
                if (path.startsWith("net.fabricmc.intermediary")) {
                    item.insert("version", "1.21.1");
                } else if (path.startsWith("net.fabricmc.fabric-loader")) {
                    item.insert("requires", QJsonArray{ QJsonObject{ { "uid", "net.fabricmc.intermediary" } } });
                } else {
                    item.insert("requires", QJsonArray{ QJsonObject{ { "uid", "net.minecraft" }, { "equals", "1.21.1" } } });
                }
                return QJsonDocument(QJsonObject{ { "versions", QJsonArray{ item } } });
            }
            if (path == "project/a/version")
                return QJsonDocument(QJsonArray{ a });
            if (path == "project/b/version")
                return QJsonDocument(QJsonArray{ b });
            if (path == "version/b1")
                return QJsonDocument(b);
            if (path == "project/a")
                return QJsonDocument(QJsonObject{ { "id", "a" }, { "title", "Mod A" }, { "project_type", "mod" } });
            if (path == "project/b")
                return QJsonDocument(QJsonObject{ { "id", "b" }, { "title", "Mod B" }, { "project_type", "mod" } });
            if (path == "search" && query.queryItemValue("facets").contains("versions:1.21.1"))
                return QJsonDocument(QJsonObject{ { "hits", hits } });
            return std::unexpected(QStringLiteral("Unknown test request: %1").arg(path));
        };
    }
};
}

class ZexoraBuilderTest : public QObject {
    Q_OBJECT
  private slots:
    void loaderAndRequiredDependency()
    {
        Catalog catalog;
        const auto pack = resolve({ "a" }, { "1.21.1", {}, {} }, catalog.callback());
        QVERIFY2(pack, qPrintable(pack ? QString() : pack.error()));
        QCOMPARE(pack->loader, QStringLiteral("Fabric"));
        QCOMPARE(pack->dependencies, QStringList{ "Mod B" });
        QCOMPARE(pack->manifest.value("files").toArray().size(), 2);
        QCOMPARE(pack->manifest.value("dependencies").toObject().value("fabric-loader").toString(), QString("0.2.0"));
        auto manual = resolve({ "a" }, { "1.21.1", "neoforge", {} }, catalog.callback());
        QVERIFY(!manual);
        QVERIFY(manual.error().contains("Mod B"));
        const auto duplicateRoot = resolve({ "a", "b" }, { "1.21.1", "fabric", "0.2.0" }, catalog.callback());
        QVERIFY(duplicateRoot && duplicateRoot->dependencies.isEmpty());
    }

    void refusesDeclaredConflictAndUnsafeFile()
    {
        Catalog catalog;
        catalog.a.insert("dependencies", QJsonArray{ QJsonObject{ { "project_id", "b" }, { "dependency_type", "incompatible" } } });
        auto pack = resolve({ "a", "b" }, { "1.21.1", "fabric", {} }, catalog.callback());
        QVERIFY(!pack);
        QVERIFY(pack.error().contains("Mod A") && pack.error().contains("Mod B"));

        auto file = catalog.a.value("files").toArray().first().toObject();
        file.insert("filename", "../a.jar");
        catalog.a.insert("files", QJsonArray{ file });
        QVERIFY(!resolve({ "a" }, { "1.21.1", "fabric", {} }, catalog.callback()));
    }

    void searchAndCloudSelection()
    {
        Catalog catalog;
        const Options options{ "1.21.1", "fabric", {}, 12 };
        const auto mods = search("Mod A", options, catalog.callback());
        QVERIFY(mods && mods->size() == 1);
        QCOMPARE(mods->first().description, QStringLiteral("Improves rendering."));
        const auto planner = [](const QUrl& url, const QByteArray& bytes) -> Result<QJsonDocument> {
            if (url.scheme() != "https" || QJsonDocument::fromJson(bytes).object().value("want").toInt() != 12)
                return std::unexpected(QStringLiteral("Unexpected request"));
            const QJsonObject message{ { "content", QStringLiteral(R"({"mods":["Mod A","Unlisted Mod"]})") } };
            return QJsonDocument(QJsonObject{ { "choices", QJsonArray{ QJsonObject{ { "message", message } } } } });
        };
        const auto result = suggest("a performance pack", options, Planner::Cloud, {}, catalog.callback(), planner);
        QVERIFY(result && result->size() == 1);
        QCOMPARE(result->first().slug, QStringLiteral("a"));
    }

    void releaseChecksumAndReportPrivacy()
    {
        const auto hex = QByteArray(64, 'A');
        const auto digest = QByteArray::fromHex(hex);
        QCOMPARE(Zexora::releaseDigest(hex + " *setup.exe\r\n", "setup.exe"), digest);
        QVERIFY(Zexora::releaseDigest(QByteArray(64, 'x') + "  setup.exe\n", "setup.exe").isEmpty());
        QVERIFY(Zexora::releaseDigest(hex + "  setup.exe\n" + hex + "  setup.exe\n", "setup.exe").isEmpty());
        QVERIFY(Zexora::releaseDigest(hex + "  other-setup.exe\n", "setup.exe").isEmpty());
        const auto report = Zexora::reportLogEvents("token=secret-123\nC:/Users/name/private.log\nOutOfMemoryError: Java heap space\n");
        QCOMPARE(report, QStringLiteral("java-heap"));
    }

    void doctorFindsMissingModsAndSafeMemory()
    {
        const QString fabric = "- Mod 'Sodium Extra' (sodium-extra) 0.5.0 requires any version of mod 'Sodium' (sodium), which is missing!\n"
                               "- Mod 'Foo' (foo) 1.0 requires version 0.100.0 or later of fabric-api, which is missing!\n";
        QCOMPARE(Zexora::missingMods(fabric), (QStringList{ "fabric-api", "Sodium" }));
        const QString forge = "\tMod ID: 'architectury', Requested by: 'jei', Expected range: '[9.0.0,)', Actual version: '[MISSING]'\n"
                              "\tMod ID: 'forge', Requested by: 'jei', Expected range: '[1,)', Actual version: '47.2.0'\n";
        QCOMPARE(Zexora::missingMods(forge), (QStringList{ "architectury" }));
        QVERIFY(Zexora::missingMods("everything is fine").isEmpty());

        QCOMPARE(Zexora::mixinMods("Mixin apply for mod create failed\nMixin apply for mod CREATE failed\n").size(), 1);
        QVERIFY(Zexora::mixinMods("no problems").isEmpty());

        QCOMPARE(Zexora::recommendedHeapMiB(0), 0);
        QCOMPARE(Zexora::recommendedHeapMiB(4096), 2048);
        QCOMPARE(Zexora::recommendedHeapMiB(8192), 5120);
        QCOMPARE(Zexora::recommendedHeapMiB(32768), 8192);
    }

    void presetRetriesOnlyIncompatibility()
    {
        Catalog catalog;
        const PinnedPack preset{ "Test", "1.21.1", "fabric", { { "b", "a" }, { "b" } } };
        int lookups = 0;
        bool offline = false;
        const CatalogRequest request = [&](Source source, const QString& path, const QUrlQuery& query) -> Result<QJsonDocument> {
            if (path == "project/b/version")
                ++lookups;
            if (offline && path == "project/a/version")
                return std::unexpected(QStringLiteral("offline"));
            return catalog.callback()(source, path, query);
        };
        const auto full = resolvePreset(preset, request);
        QVERIFY(full);
        QCOMPARE(full->projects, preset.attempts.first());
        QCOMPARE(full->pack.manifest.value("name").toString(), preset.name);
        catalog.a = version("a", { "forge" });
        lookups = 0;
        const auto reduced = resolvePreset(preset, request);
        QVERIFY(reduced);
        QCOMPARE(reduced->projects, preset.attempts.last());
        QCOMPARE(reduced->pack.manifest.value("files").toArray().size(), 1);
        QCOMPARE(lookups, 1);
        offline = true;
        const auto failed = resolvePreset(preset, request);
        QVERIFY(!failed);
        QVERIFY(failed.error().contains("offline"));
    }

    void pinnedPackIsFixedAndSafe()
    {
        const auto& pack = Zexora::Builder::pinnedPack();
        QCOMPARE(pack.name, QStringLiteral("Zexora Pack"));
        QCOMPARE(pack.minecraft, QStringLiteral("1.21.4"));
        QCOMPARE(pack.loader, QStringLiteral("fabric"));
        QVERIFY(pack.attempts.size() >= 2);
        for (const auto& mods : pack.attempts) {
            QVERIFY(mods.contains("sodium") && mods.contains("fabric-api"));
            QCOMPARE(mods.size(), QSet<QString>(mods.begin(), mods.end()).size());
        }
        // Every fallback is a subset of the full list, so a smaller pack never adds something new.
        for (const auto& mods : pack.attempts)
            for (const auto& mod : mods)
                QVERIFY(pack.attempts.first().contains(mod));
        QVERIFY(pack.attempts.first().size() > pack.attempts.last().size());
    }
};

QTEST_GUILESS_MAIN(ZexoraBuilderTest)
#include "ZexoraBuilder_test.moc"
