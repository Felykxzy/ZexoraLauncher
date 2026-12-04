// SPDX-License-Identifier: GPL-3.0-only
#pragma once
#include <QCoreApplication>
#include <QDateTime>
#include <QDir>
#include <QFileInfo>
#include <QJsonDocument>
#include <QJsonObject>
#include <QLocalSocket>
#include <QRegularExpression>
#include <QStringList>
#include <QTimer>
#include <QUuid>
#include <QtEndian>
#include <functional>
#include <utility>

namespace ZexoraDiscord {
inline constexpr auto ApplicationId = "1577412927840067724";
inline constexpr qsizetype MaxPayload = 64 * 1024;
inline QByteArray frame(quint32 opcode, const QByteArray& payload)
{
    QByteArray result(8, '\0');
    qToLittleEndian(opcode, result.data());
    qToLittleEndian(quint32(payload.size()), result.data() + 4);
    return result + payload;
}
inline QJsonObject activity(const QString& version, const QString& loader, qint64 started, bool playing)
{
    static const QRegularExpression safe(QStringLiteral("\\A[A-Za-z0-9][A-Za-z0-9._+\\-]{0,63}\\z"));
    const QStringList loaders{"Vanilla", "Fabric", "Forge", "NeoForge", "Quilt"};
    const auto detail = playing ? (safe.match(version).hasMatch() ? QStringLiteral("Minecraft ") + version : QStringLiteral("Minecraft"))
                                : QStringLiteral("In the launcher");
    const auto state = playing && loaders.contains(loader) ? loader : (playing ? QStringLiteral("Playing") : QStringLiteral("Preparing to play"));
    return {{"details", detail}, {"state", state}, {"timestamps", QJsonObject{{"start", started}}},
            {"assets", QJsonObject{{"large_image", "zexora"}, {"large_text", "Zexora Launcher"}}},
            {"instance", false}};
}
inline QJsonObject setActivity(const QJsonValue& value, qint64 pid)
{
    return {{"cmd", "SET_ACTIVITY"}, {"args", QJsonObject{{"pid", pid}, {"activity", value}}},
            {"nonce", QUuid::createUuid().toString(QUuid::WithoutBraces)}};
}
struct State {
    bool enabled = false;
    bool playing = false;
    QString instanceId;
    QString version;
    QString loader;
};
class Presence final : public QObject {
public:
    explicit Presence(QObject* parent, std::function<State()> provider)
        : QObject(parent), m_provider(std::move(provider))
    {
        m_socket.setReadBufferSize(MaxPayload + 8);
        m_tick.setInterval(1000);
        connect(&m_tick, &QTimer::timeout, this, [this] { update(); });
        connect(&m_socket, &QLocalSocket::connected, this, [this] {
            reset();
            m_connectedAt = QDateTime::currentMSecsSinceEpoch();
            send(0, QJsonDocument(QJsonObject{{"v", 1}, {"client_id", ApplicationId}}).toJson(QJsonDocument::Compact));
        });
        connect(&m_socket, &QLocalSocket::readyRead, this, [this] { readFrames(); });
        connect(&m_socket, &QLocalSocket::disconnected, this, [this] { reset(); });
        connect(&m_socket, &QLocalSocket::errorOccurred, this, [this](QLocalSocket::LocalSocketError) { reset(); });
        m_tick.start();
    }
    void stop() { m_tick.stop(); disconnectActivity(); }
private:
    void reset() { m_ready = false; m_buffer.clear(); m_previous = QJsonObject(); }
    void send(quint32 op, const QByteArray& bytes)
    {
        if (m_socket.state() == QLocalSocket::ConnectedState && bytes.size() <= MaxPayload
            && m_socket.bytesToWrite() <= MaxPayload) {
            m_socket.write(frame(op, bytes));
            m_socket.flush();
        }
    }
    void publish(const QJsonValue& value)
    {
        send(1, QJsonDocument(setActivity(value, QCoreApplication::applicationPid())).toJson(QJsonDocument::Compact));
    }
    void disconnectActivity()
    {
        if (m_ready && m_socket.state() == QLocalSocket::ConnectedState)
            publish(QJsonValue(QJsonValue::Null));
        m_socket.disconnectFromServer();
        reset();
        m_enabled = false;
    }
    static QStringList endpoints()
    {
        QStringList list;
#ifdef Q_OS_WIN
        for (int i = 0; i < 10; ++i) list << QStringLiteral("discord-ipc-%1").arg(i);
#else
        QStringList roots{qEnvironmentVariable("XDG_RUNTIME_DIR"), qEnvironmentVariable("TMPDIR"),
                          qEnvironmentVariable("TMP"), qEnvironmentVariable("TEMP"), QStringLiteral("/tmp")};
        roots.removeAll(QString());
        roots.removeDuplicates();
        for (const auto& root : roots) {
            if (!QDir::isAbsolutePath(root)) continue;
            for (int i = 0; i < 10; ++i) {
                const auto name = QStringLiteral("discord-ipc-%1").arg(i);
                for (const auto& sub : {QString(), QStringLiteral("app/com.discordapp.Discord/")}) {
                    const auto path = QDir(root).filePath(sub + name);
                    if (QFileInfo::exists(path)) list << path;
                }
            }
        }
#endif
        return list;
    }
    void update()
    {
        const auto state = m_provider();
        if (!state.enabled) {
            if (m_enabled) disconnectActivity();
            return;
        }
        const auto now = QDateTime::currentMSecsSinceEpoch();
        if (!m_enabled || state.playing != m_playing || state.instanceId != m_instanceId) {
            m_started = now / 1000;
            m_playing = state.playing;
            m_instanceId = state.instanceId;
            m_enabled = true;
        }
        if (m_socket.state() == QLocalSocket::UnconnectedState) {
            if (now < m_nextAttempt) return;
            const auto candidates = endpoints();
            if (candidates.isEmpty()) { m_nextAttempt = now + 15000; return; }
            const auto index = qsizetype(m_endpoint++ % quint64(candidates.size()));
            m_nextAttempt = now + (index == candidates.size() - 1 ? 15000 : 1000);
            m_connectedAt = now;
            m_socket.connectToServer(candidates.at(index), QIODevice::ReadWrite);
            return;
        }
        if (!m_ready) {
            if (now - m_connectedAt > 8000) m_socket.abort();
            return;
        }
        const auto current = activity(state.version, state.loader, m_started, state.playing);
        if (current != m_previous) { publish(current); m_previous = current; }
    }
    void readFrames()
    {
        m_buffer += m_socket.read(MaxPayload + 8);
        while (m_buffer.size() >= 8) {
            const auto op = qFromLittleEndian<quint32>(m_buffer.constData());
            const auto size = qFromLittleEndian<quint32>(m_buffer.constData() + 4);
            if (size > MaxPayload) { m_socket.abort(); reset(); return; }
            if (m_buffer.size() < 8 + qsizetype(size)) break;
            const auto payload = m_buffer.mid(8, size);
            m_buffer.remove(0, 8 + qsizetype(size));
            if (op == 3) { send(4, payload); continue; }
            if (op == 2) { m_socket.abort(); reset(); return; }
            if (op == 1) {
                const auto obj = QJsonDocument::fromJson(payload).object();
                if (obj.value("cmd").toString() == "DISPATCH" && obj.value("evt").toString() == "READY") {
                    m_ready = true;
                    m_previous = QJsonObject();
                }
            }
        }
        if (m_buffer.size() > MaxPayload + 8) { m_socket.abort(); reset(); }
    }
    std::function<State()> m_provider;
    QLocalSocket m_socket;
    QTimer m_tick;
    QByteArray m_buffer;
    QJsonObject m_previous;
    QString m_instanceId;
    qint64 m_started = 0, m_connectedAt = 0, m_nextAttempt = 0;
    quint64 m_endpoint = 0;
    bool m_enabled = false, m_ready = false, m_playing = false;
};
} // namespace ZexoraDiscord
