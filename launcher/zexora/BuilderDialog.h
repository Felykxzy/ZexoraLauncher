// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include <QString>

class QNetworkAccessManager;
class QWidget;

QString zexoraBuildPack(QWidget* parent, QNetworkAccessManager& network, const QString& output);

// Resolves the built-in Zexora pack from Modrinth and writes it as a .mrpack to `output`.
// Returns the pack name, or an empty string with `error` filled (empty error means cancelled).
QString zexoraBuildPinnedPack(QWidget* parent, QNetworkAccessManager& network, const QString& output, QString& error);
