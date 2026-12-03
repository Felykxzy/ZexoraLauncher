// SPDX-License-Identifier: GPL-3.0-only
#pragma once
#include <QLocale>
#include <QString>
#include "Application.h"
#include "settings/SettingsObject.h"
inline QString zexoraText(const char* en, const char* ru, const char* uk)
{
    const auto lang = QLocale(APPLICATION->settings()->get("Language").toString()).language();
    return QString::fromUtf8(lang == QLocale::Russian ? ru : lang == QLocale::Ukrainian ? uk : en);
}
