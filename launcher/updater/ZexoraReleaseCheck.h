// SPDX-License-Identifier: GPL-3.0-only
#pragma once
#include <QDesktopServices>
#include <QJsonArray>
#include <QJsonDocument>
#include <QJsonObject>
#include <QMessageBox>
#include <QNetworkAccessManager>
#include <QNetworkReply>
#include <QNetworkRequest>
#include <QRegularExpression>
#include <QUrl>
#include <array>
#include <optional>
#include "Application.h"
#include "BuildConfig.h"
#include "ZexoraStrings.h"

// Accept only our numeric release and alpha/beta/rc tag format.
inline std::optional<std::array<int, 5>> zexoraReleaseVersion(const QString& tag)
{
    static const QRegularExpression pattern(QStringLiteral(R"(^v?(\d{1,6})\.(\d{1,6})\.(\d{1,6})(?:-(alpha|beta|rc)\.(\d{1,6}))?$)"));
    const auto match = pattern.match(tag);
    if (!match.hasMatch())
        return std::nullopt;
    const auto stage = match.captured(4);
    return std::array<int, 5>{match.captured(1).toInt(), match.captured(2).toInt(), match.captured(3).toInt(),
        stage == "alpha" ? 0 : stage == "beta" ? 1 : stage == "rc" ? 2 : 3, match.captured(5).toInt()};
}

inline void zexoraCheckRelease(QWidget* parent, bool interactive)
{
    if (parent->property("zexoraReleaseCheckRunning").toBool())
        return;
    parent->setProperty("zexoraReleaseCheckRunning", true);
    QNetworkRequest request(QUrl(QStringLiteral("https://api.github.com/repos/Felykxzy/ZexoraLauncher/releases?per_page=30")));
    request.setRawHeader("Accept", "application/vnd.github+json");
    request.setRawHeader("User-Agent", "ZexoraLauncher");
    request.setAttribute(QNetworkRequest::RedirectPolicyAttribute, QNetworkRequest::SameOriginRedirectPolicy);
    request.setTransferTimeout(15000);
    auto* reply = APPLICATION->network()->get(request);
    // Keep a bounded response and release the reply even if the window closes.
    QObject::connect(reply, &QNetworkReply::readyRead, reply, [reply] {
        if (reply->bytesAvailable() > 2 * 1024 * 1024)
            reply->abort();
    });
    QObject::connect(reply, &QNetworkReply::finished, reply, &QObject::deleteLater);
    QObject::connect(reply, &QNetworkReply::finished, parent, [parent, interactive, reply] {
        parent->setProperty("zexoraReleaseCheckRunning", false);
        const auto document = QJsonDocument::fromJson(reply->readAll());
        if (reply->error() != QNetworkReply::NoError || !document.isArray()) {
            if (interactive)
                QMessageBox::warning(parent, zexoraText("Zexora updates", "Обновления Zexora", "Оновлення Zexora"), zexoraText("Could not check GitHub releases. Try again later.", "Не удалось проверить релизы GitHub. Попробуйте позже.", "Не вдалося перевірити релізи GitHub. Спробуйте пізніше."));
            return;
        }
        const auto current = zexoraReleaseVersion(BuildConfig.printableVersionString());
        if (!current)
            return;
        auto best = *current;
        QString tag;
        for (const auto& value : document.array()) {
            const auto release = value.toObject();
            if (release.value("draft").toBool() || (best[3] == 3 && (*current)[3] == 3 && release.value("prerelease").toBool()))
                continue;
            const auto candidateTag = release.value("tag_name").toString();
            const auto candidate = zexoraReleaseVersion(candidateTag);
            if (candidate && *candidate > best && !release.value("assets").toArray().isEmpty()) {
                best = *candidate;
                tag = candidateTag;
            }
        }
        if (tag.isEmpty()) {
            if (interactive)
                QMessageBox::information(parent, zexoraText("Zexora updates", "Обновления Zexora", "Оновлення Zexora"), zexoraText("No newer release found.", "Новых версий нет.", "Нових версій немає."));
            return;
        }
        if (QMessageBox::question(parent, zexoraText("Zexora updates", "Обновления Zexora", "Оновлення Zexora"),
            zexoraText("Version %1 is available. Open the official Zexora release page? Close the launcher before installing.", "Доступна версия %1. Открыть официальную страницу релиза? Перед установкой закройте лаунчер.", "Доступна версія %1. Відкрити офіційну сторінку релізу? Перед встановленням закрийте лаунчер.").arg(tag))
            == QMessageBox::Yes) {
            // Construct the destination from a strictly validated tag; never execute downloaded files.
            QDesktopServices::openUrl(QUrl(QStringLiteral("https://github.com/Felykxzy/ZexoraLauncher/releases/tag/") + tag));
        }
    });
}
