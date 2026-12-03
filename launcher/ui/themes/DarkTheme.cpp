// SPDX-License-Identifier: GPL-3.0-only
/*
 *  Prism Launcher - Minecraft Launcher
 *  Copyright (C) 2024 Tayou <git@tayou.org>
 *  Copyright (C) 2024 TheKodeToad <TheKodeToad@proton.me>
 *
 *  This program is free software: you can redistribute it and/or modify
 *  it under the terms of the GNU General Public License as published by
 *  the Free Software Foundation, version 3.
 *
 *  This program is distributed in the hope that it will be useful,
 *  but WITHOUT ANY WARRANTY; without even the implied warranty of
 *  MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 *  GNU General Public License for more details.
 *
 *  You should have received a copy of the GNU General Public License
 *  along with this program.  If not, see <https://www.gnu.org/licenses/>.
 *
 * This file incorporates work covered by the following copyright and
 * permission notice:
 *
 *      Copyright 2013-2021 MultiMC Contributors
 *
 *      Licensed under the Apache License, Version 2.0 (the "License");
 *      you may not use this file except in compliance with the License.
 *      You may obtain a copy of the License at
 *
 *          http://www.apache.org/licenses/LICENSE-2.0
 *
 *      Unless required by applicable law or agreed to in writing, software
 *      distributed under the License is distributed on an "AS IS" BASIS,
 *      WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *      See the License for the specific language governing permissions and
 *      limitations under the License.
 */
#include "DarkTheme.h"

#include <QObject>

QString DarkTheme::id()
{
    return "dark";
}

QString DarkTheme::name()
{
    return QObject::tr("Dark");
}

QPalette DarkTheme::colorScheme()
{
    QPalette darkPalette;
    darkPalette.setColor(QPalette::Window, QColor("#0b0e13"));
    darkPalette.setColor(QPalette::WindowText, QColor("#e9eff6"));
    darkPalette.setColor(QPalette::Base, QColor("#121821"));
    darkPalette.setColor(QPalette::AlternateBase, QColor("#18202b"));
    darkPalette.setColor(QPalette::ToolTipBase, QColor("#18202b"));
    darkPalette.setColor(QPalette::ToolTipText, QColor("#e9eff6"));
    darkPalette.setColor(QPalette::Text, QColor("#e9eff6"));
    darkPalette.setColor(QPalette::Button, QColor("#18202b"));
    darkPalette.setColor(QPalette::ButtonText, QColor("#e9eff6"));
    darkPalette.setColor(QPalette::BrightText, QColor("#ff6b6b"));
    darkPalette.setColor(QPalette::Link, QColor("#ffb020"));
    darkPalette.setColor(QPalette::Highlight, QColor("#ffb020"));
    darkPalette.setColor(QPalette::HighlightedText, QColor("#2b1a00"));
    darkPalette.setColor(QPalette::PlaceholderText, QColor("#8996a8"));
    darkPalette.setColor(QPalette::Mid, QColor("#222c39"));
    darkPalette.setColor(QPalette::Midlight, QColor("#18202b"));
    darkPalette.setColor(QPalette::Dark, QColor("#0e1218"));
    darkPalette.setColor(QPalette::Light, QColor("#121821"));
    return fadeInactive(darkPalette, fadeAmount(), fadeColor());
}

double DarkTheme::fadeAmount()
{
    return 0.5;
}

QColor DarkTheme::fadeColor()
{
    return QColor("#0b0e13");
}

bool DarkTheme::hasStyleSheet()
{
    return true;
}

QString DarkTheme::appStyleSheet()
{
    return QStringLiteral(R"ZEXORA(QMainWindow, QDialog { background: #0b0e13; }
QToolBar#mainToolBar, QToolBar#instanceToolBar, QToolBar#newsToolBar { background: #0e1218; border: 0; spacing: 5px; padding: 6px; }
QToolBar#mainToolBar { border-bottom: 1px solid #222c39; }
QToolBar#instanceToolBar { border-left: 1px solid #222c39; }
QStatusBar { background: #0e1218; border-top: 1px solid #222c39; }
QToolBar QToolButton { border: 1px solid transparent; border-radius: 7px; padding: 6px; }
QToolBar QToolButton:hover { background: #18202b; border-color: #222c39; }
QToolBar#mainToolBar QToolButton { min-height: 24px; }
QToolBar#instanceToolBar QToolButton { padding: 7px; }
QToolBar QToolButton:focus { border-color: #ffb020; }
QToolBar QToolButton:checked { background: #18202b; border-color: #ffb020; }
QToolButton#zexoraAddButton, QToolButton#zexoraLaunchButton { background: #ffb020; color: #2b1a00; font-weight: 700; border: 1px solid #ffb020; }
QToolButton#zexoraAddButton:hover, QToolButton#zexoraLaunchButton:hover { background: #ffc95a; }
QToolButton#zexoraAddButton:disabled, QToolButton#zexoraLaunchButton:disabled { background: #18202b; color: #8996a8; border-color: #222c39; }
QPushButton { background: #18202b; border: 1px solid #222c39; border-radius: 7px; padding: 6px 12px; }
QPushButton:hover, QPushButton:focus { border-color: #ffb020; }
QPushButton:disabled { color: #8996a8; }
QLineEdit, QPlainTextEdit, QTextEdit { background: #121821; border: 1px solid #222c39; border-radius: 7px; padding: 5px; }
QLineEdit:focus, QPlainTextEdit:focus, QTextEdit:focus { border-color: #ffb020; }
QGroupBox { border: 1px solid #222c39; border-radius: 8px; margin-top: 9px; padding-top: 8px; }
QGroupBox::title { subcontrol-origin: margin; left: 8px; padding: 0 4px; }
QTabWidget::pane { border: 1px solid #222c39; }
QTabBar::tab { padding: 7px 12px; border-bottom: 2px solid transparent; }
QTabBar::tab:selected { color: #ffb020; border-bottom-color: #ffb020; }
QHeaderView::section { background: #18202b; border: 0; border-bottom: 1px solid #222c39; padding: 6px; }
QLabel#zexoraBrandName { font-weight: 700; font-size: 19px; color: #ffb020; }
QLabel#zexoraLibraryTitle { font-weight: 700; font-size: 25px; }
QLabel#zexoraLibrarySubtitle { color: #8996a8; }
QMenu { background: #121821; border: 1px solid #222c39; }
QMenu::item:selected { background: #ffb020; color: #2b1a00; }
QAbstractItemView#zexoraInstanceView { border: 1px solid #222c39; border-radius: 9px; }
QToolBar::separator { background: #222c39; width: 1px; margin: 4px; }
QProgressBar { border: 1px solid #222c39; border-radius: 4px; text-align: center; }
QProgressBar::chunk { background: #ffb020; border-radius: 3px; })ZEXORA");
}

QString DarkTheme::tooltip()
{
    return "";
}
