// SPDX-License-Identifier: GPL-3.0-only
#include <QtTest>
#include "ZexoraDiscordPresence.h"
class ZexoraDiscordPresenceTest : public QObject {
    Q_OBJECT
private slots:
    void frameEncoding()
    {
        QCOMPARE(ZexoraDiscord::frame(1, QByteArray("{}")).toHex(), QByteArray("01000000020000007b7d"));
    }
    void privacyAndActivity()
    {
        const auto playing = ZexoraDiscord::activity("1.21.1", "Fabric", 123, true);
        QCOMPARE(playing.value("details").toString(), QString("Minecraft 1.21.1"));
        QCOMPARE(playing.value("state").toString(), QString("Fabric"));
        QCOMPARE(playing.value("assets").toObject().value("large_image").toString(), QString("zexora"));
        QCOMPARE(playing.value("timestamps").toObject().value("start").toInt(), 123);
        const auto unsafe = ZexoraDiscord::activity("account@example.org", "private server", 123, true);
        QCOMPARE(unsafe.value("details").toString(), QString("Minecraft"));
        QCOMPARE(unsafe.value("state").toString(), QString("Playing"));
        QCOMPARE(ZexoraDiscord::activity({}, {}, 123, false).value("details").toString(), QString("In the launcher"));
        QVERIFY(ZexoraDiscord::setActivity(QJsonValue(QJsonValue::Null), 42).value("args").toObject().value("activity").isNull());
    }
};
QTEST_GUILESS_MAIN(ZexoraDiscordPresenceTest)
#include "ZexoraDiscordPresence_test.moc"
