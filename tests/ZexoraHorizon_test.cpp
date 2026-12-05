// SPDX-License-Identifier: GPL-3.0-only
#include <QtTest>
#include "ZexoraHorizon.h"
class ZexoraHorizonTest : public QObject {
    Q_OBJECT
private slots:
    void isolation() { QVERIFY(zexoraHorizonIsolationTest()); }
    void overlap() {
        QTemporaryDir root;
        QVERIFY(root.isValid());
        QVERIFY(zexoraHorizonOverlap(root.path(), root.filePath("child")));
        QVERIFY(!zexoraHorizonOverlap(root.filePath("instances"), root.filePath("horizon")));
    }
    void environment() {
        QTemporaryDir root;
        auto env = zexoraHorizonEnvironment(root.path());
        QVERIFY(!env.contains("OPENROUTER_API_KEY"));
        QVERIFY(!env.contains("OPENAI_API_KEY"));
        QVERIFY(!env.contains("ZEXORA_SHARED_AI_URL"));
        QVERIFY(!env.contains("ZEXORA_GATEWAY_SECRET"));
    }
};
QTEST_GUILESS_MAIN(ZexoraHorizonTest)
#include "ZexoraHorizon_test.moc"
