// SPDX-License-Identifier: GPL-3.0-only
#include "ZexoraVerifiedInstall.h"

#include "Application.h"
#include "Result.h"
#include "ZexoraStrings.h"
#include "zexora/ReleaseDigest.h"

#include <QCryptographicHash>
#include <QDir>
#include <QEventLoop>
#include <QFileInfo>
#include <QMessageBox>
#include <QNetworkAccessManager>
#include <QNetworkReply>
#include <QProgressDialog>
#include <QProcess>
#include <QSaveFile>
#include <QSettings>
#include <QTemporaryDir>
#include <QTimer>
#include <QSysInfo>
#include <functional>
#include <QUrl>

namespace {

constexpr qint64 maximumInstaller = 512LL * 1024 * 1024;

bool releaseAssetUrl(const QUrl& url)
{
    const auto host = url.host();
    return url.isValid() && url.scheme() == "https" && (url.port() == -1 || url.port() == 443)
        && url.userInfo().isEmpty() && (host == "github.com" || host == "release-assets.githubusercontent.com"
            || host == "objects.githubusercontent.com" || host == "github-releases.githubusercontent.com");
}

Result<> fetchAsset(QNetworkAccessManager& network, const QUrl& url, qint64 limit, QProgressDialog& progress,
                    const std::function<bool(const QByteArray&)>& consume)
{
    QNetworkRequest request(url);
    request.setAttribute(QNetworkRequest::RedirectPolicyAttribute, QNetworkRequest::UserVerifiedRedirectPolicy);
    request.setAttribute(QNetworkRequest::AuthenticationReuseAttribute, QNetworkRequest::Manual);
    request.setAttribute(QNetworkRequest::CookieLoadControlAttribute, QNetworkRequest::Manual);
    request.setAttribute(QNetworkRequest::CookieSaveControlAttribute, QNetworkRequest::Manual);
    request.setRawHeader("User-Agent", "ZexoraLauncher");
    request.setTransferTimeout(30000);
    request.setMaximumRedirectsAllowed(4);

    auto* reply = network.get(request);
    reply->setReadBufferSize(256 * 1024);
    QEventLoop loop;
    QTimer deadline;
    deadline.setSingleShot(true);
    QObject::connect(&deadline, &QTimer::timeout, reply, &QNetworkReply::abort);
    QObject::connect(reply, &QNetworkReply::redirected, reply, [reply](const QUrl& target) {
        if (releaseAssetUrl(reply->url().resolved(target)))
            emit reply->redirectAllowed();
        else
            reply->abort();
    });
    QObject::connect(&progress, &QProgressDialog::canceled, reply, &QNetworkReply::abort);
    QObject::connect(reply, &QNetworkReply::finished, &loop, &QEventLoop::quit);
    qint64 received = 0;
    bool valid = true;
    auto drain = [&] {
        if (reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt() != 200) {
            reply->readAll();
            return;
        }
        while (reply->bytesAvailable() > 0 && valid) {
            const auto chunk = reply->read(64 * 1024);
            if (chunk.isEmpty())
                break;
            received += chunk.size();
            valid = received <= limit && consume(chunk);
        }
        if (!valid && !reply->isFinished())
            reply->abort();
    };
    QObject::connect(reply, &QNetworkReply::readyRead, &loop, drain);
    QObject::connect(reply, &QNetworkReply::downloadProgress, &progress, [&](qint64 bytes, qint64 total) {
        if (total > 0)
            progress.setValue(qBound(0, static_cast<int>(bytes * 100 / total), 100));
    });
    deadline.start(10 * 60 * 1000);
    if (!reply->isFinished())
        loop.exec();
    drain();
    const auto code = reply->attribute(QNetworkRequest::HttpStatusCodeAttribute).toInt();
    const bool success = valid && code == 200 && reply->error() == QNetworkReply::NoError && releaseAssetUrl(reply->url());
    QObject::disconnect(reply, nullptr, &progress, nullptr);
    reply->deleteLater();
    if (!success) {
        return std::unexpected(zexoraText("Download failed or exceeded the expected size.",
            "Не удалось скачать файл или его размер оказался больше ожидаемого.",
            "Не вдалося завантажити файл або його розмір перевищив очікуваний."));
    }
    return {};
}

}

bool zexoraCanInstallWindowsUpdate()
{
#ifdef Q_OS_WIN
    QSettings registry(QStringLiteral("HKEY_CURRENT_USER\\Software\\ZexoraLauncher"), QSettings::NativeFormat);
    const auto path = registry.value("InstallDir").toString();
    if (path.isEmpty())
        return false;
    const QFileInfo install(path);
    const QFileInfo running(QCoreApplication::applicationDirPath());
    const auto installedPath = install.canonicalFilePath();
    return QSysInfo::currentCpuArchitecture() == "x86_64" && !installedPath.isEmpty()
        && running.canonicalFilePath().compare(installedPath, Qt::CaseInsensitive) == 0
        && !QFileInfo::exists(QDir(installedPath).filePath("portable.txt"))
        && APPLICATION->updatesAreAllowed();
#else
    return false;
#endif
}

void zexoraInstallWindowsUpdate(QWidget* parent, const QString& tag, const QString& filename, qint64 size, const QByteArray& githubDigest)
{
    const auto title = zexoraText("Zexora update", "Обновление Zexora", "Оновлення Zexora");
    auto warning = [&](const QString& message) {
        QMessageBox box(QMessageBox::Warning, title, message, QMessageBox::Ok, parent);
        box.setTextFormat(Qt::PlainText);
        box.exec();
    };
    if (!zexoraCanInstallWindowsUpdate())
        return;
    if (size <= 0 || size > maximumInstaller || githubDigest.size() != 32) {
        warning(zexoraText("The release has no verified installer metadata.", "В релизе отсутствуют данные для проверки установщика.",
                           "У релізі відсутні дані для перевірки встановлювача."));
        return;
    }

    const auto base = QStringLiteral("https://github.com/Felykxzy/ZexoraLauncher/releases/download/") + tag + '/';
    auto* network = APPLICATION->network();
    QProgressDialog progress(zexoraText("Downloading Zexora update…", "Скачиваем обновление Zexora…", "Завантажуємо оновлення Zexora…"),
                             zexoraText("Cancel", "Отмена", "Скасувати"), 0, 100, parent);
    progress.setWindowModality(Qt::ApplicationModal);
    progress.setAutoClose(false);
    progress.setAutoReset(false);
    progress.setMinimumDuration(0);
    progress.setValue(0);
    progress.show();
    QByteArray manifest;
    const auto manifestResult = fetchAsset(*network, QUrl(base + "SHA256SUMS.txt"), 64 * 1024, progress,
        [&](const QByteArray& bytes) {
            manifest.append(bytes);
            return true;
        });
    auto fail = [&](const QString& message) {
        if (!progress.wasCanceled()) {
            progress.hide();
            warning(message);
        }
    };
    if (!manifestResult || progress.wasCanceled()) {
        if (!manifestResult)
            fail(manifestResult.error());
        return;
    }
    const auto digest = Zexora::releaseDigest(manifest, filename.toUtf8());
    const auto mismatch = zexoraText("The installer SHA-256 does not match the release.",
        "Контрольная сумма SHA-256 установщика не совпала с релизом.",
        "Контрольна сума SHA-256 встановлювача не збіглася з релізом.");
    if (digest != githubDigest) {
        fail(mismatch);
        return;
    }

    QTemporaryDir staging(QDir::temp().filePath("zexora-update-XXXXXX"));
    QSaveFile file(QDir(staging.path()).filePath(filename));
    const auto diskFailure = zexoraText("Could not save the update installer.", "Не удалось сохранить установщик обновления.",
                                       "Не вдалося зберегти встановлювач оновлення.");
    if (!staging.isValid() || !file.open(QIODevice::WriteOnly)) {
        fail(diskFailure);
        return;
    }
    progress.setValue(0);
    QCryptographicHash hash(QCryptographicHash::Sha256);
    qint64 bytesWritten = 0;
    const auto installerResult = fetchAsset(*network, QUrl(base + filename), size, progress,
        [&](const QByteArray& bytes) {
            hash.addData(bytes);
            bytesWritten += bytes.size();
            return file.write(bytes) == bytes.size();
        });
    if (progress.wasCanceled())
        return;
    if (!installerResult) {
        fail(installerResult.error());
        return;
    }
    if (bytesWritten != size || hash.result() != digest) {
        fail(mismatch);
        return;
    }
    if (!file.commit()) {
        fail(diskFailure);
        return;
    }

    progress.hide();
    if (!zexoraCanInstallWindowsUpdate())
        return;
    if (!QProcess::startDetached(file.fileName(), {}, staging.path())) {
        warning(zexoraText("Could not start the verified installer.", "Не удалось запустить проверенный установщик.",
                           "Не вдалося запустити перевірений встановлювач."));
        return;
    }
    staging.setAutoRemove(false);
    QCoreApplication::quit();
}
