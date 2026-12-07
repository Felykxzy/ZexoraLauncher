// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include <QString>

class QNetworkAccessManager;
class QWidget;

QString zexoraBuildPack(QWidget* parent, QNetworkAccessManager& network, const QString& output);
