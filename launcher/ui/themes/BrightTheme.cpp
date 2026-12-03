// SPDX-License-Identifier: GPL-3.0-only
/*
 *  Prism Launcher - Minecraft Launcher
 *  Copyright (C) 2024 Tayou <git@tayou.org>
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
#include "BrightTheme.h"

#include <QObject>

QString BrightTheme::id()
{
    return "bright";
}

QString BrightTheme::name()
{
    return QObject::tr("Bright");
}

QPalette BrightTheme::colorScheme()
{
    QPalette brightPalette;
    brightPalette.setColor(QPalette::Window, QColor("#f4f1ec"));
    brightPalette.setColor(QPalette::WindowText, QColor("#1c2430"));
    brightPalette.setColor(QPalette::Base, QColor("#ffffff"));
    brightPalette.setColor(QPalette::AlternateBase, QColor("#f3efe8"));
    brightPalette.setColor(QPalette::ToolTipBase, QColor("#f3efe8"));
    brightPalette.setColor(QPalette::ToolTipText, QColor("#1c2430"));
    brightPalette.setColor(QPalette::Text, QColor("#1c2430"));
    brightPalette.setColor(QPalette::Button, QColor("#f3efe8"));
    brightPalette.setColor(QPalette::ButtonText, QColor("#1c2430"));
    brightPalette.setColor(QPalette::BrightText, QColor("#c0392b"));
    brightPalette.setColor(QPalette::Link, QColor("#d97f00"));
    brightPalette.setColor(QPalette::Highlight, QColor("#d97f00"));
    brightPalette.setColor(QPalette::HighlightedText, QColor("#ffffff"));
    brightPalette.setColor(QPalette::PlaceholderText, QColor("#6b7482"));
    brightPalette.setColor(QPalette::Mid, QColor("#ddd6ca"));
    brightPalette.setColor(QPalette::Midlight, QColor("#f3efe8"));
    brightPalette.setColor(QPalette::Dark, QColor("#ece8e1"));
    brightPalette.setColor(QPalette::Light, QColor("#ffffff"));
    return fadeInactive(brightPalette, fadeAmount(), fadeColor());
}

double BrightTheme::fadeAmount()
{
    return 0.5;
}

QColor BrightTheme::fadeColor()
{
    return QColor("#f4f1ec");
}

bool BrightTheme::hasStyleSheet()
{
    return true;
}

QString BrightTheme::appStyleSheet()
{
    return QStringLiteral(R"ZEXORA(QMainWindow, QDialog { background: #f4f1ec; }
QToolBar#mainToolBar, QToolBar#instanceToolBar, QToolBar#newsToolBar { background: #ece8e1; border: 0; spacing: 5px; padding: 6px; }
QToolBar#mainToolBar { border-bottom: 1px solid #ddd6ca; }
QToolBar#instanceToolBar { border-left: 1px solid #ddd6ca; }
QStatusBar { background: #ece8e1; border-top: 1px solid #ddd6ca; }
QToolBar QToolButton { border: 1px solid transparent; border-radius: 7px; padding: 6px; }
QToolBar QToolButton:hover { background: #f3efe8; border-color: #ddd6ca; }
QToolBar#mainToolBar QToolButton { min-height: 24px; }
QToolBar#instanceToolBar QToolButton { padding: 7px; }
QToolBar QToolButton:focus { border-color: #d97f00; }
QToolBar QToolButton:checked { background: #f3efe8; border-color: #d97f00; }
QToolButton#zexoraAddButton, QToolButton#zexoraLaunchButton { background: #d97f00; color: #ffffff; font-weight: 700; border: 1px solid #d97f00; }
QToolButton#zexoraAddButton:hover, QToolButton#zexoraLaunchButton:hover { background: #e89a2a; }
QToolButton#zexoraAddButton:disabled, QToolButton#zexoraLaunchButton:disabled { background: #f3efe8; color: #6b7482; border-color: #ddd6ca; }
QPushButton { background: #f3efe8; border: 1px solid #ddd6ca; border-radius: 7px; padding: 6px 12px; }
QPushButton:hover, QPushButton:focus { border-color: #d97f00; }
QPushButton:disabled { color: #6b7482; }
QLineEdit, QPlainTextEdit, QTextEdit { background: #ffffff; border: 1px solid #ddd6ca; border-radius: 7px; padding: 5px; }
QLineEdit:focus, QPlainTextEdit:focus, QTextEdit:focus { border-color: #d97f00; }
QGroupBox { border: 1px solid #ddd6ca; border-radius: 8px; margin-top: 9px; padding-top: 8px; }
QGroupBox::title { subcontrol-origin: margin; left: 8px; padding: 0 4px; }
QTabWidget::pane { border: 1px solid #ddd6ca; }
QTabBar::tab { padding: 7px 12px; border-bottom: 2px solid transparent; }
QTabBar::tab:selected { color: #d97f00; border-bottom-color: #d97f00; }
QHeaderView::section { background: #f3efe8; border: 0; border-bottom: 1px solid #ddd6ca; padding: 6px; }
QLabel#zexoraBrandName { font-weight: 700; font-size: 19px; color: #d97f00; }
QLabel#zexoraLibraryTitle { font-weight: 700; font-size: 25px; }
QLabel#zexoraLibrarySubtitle { color: #6b7482; }
QMenu { background: #ffffff; border: 1px solid #ddd6ca; }
QMenu::item:selected { background: #d97f00; color: #ffffff; }
QAbstractItemView#zexoraInstanceView { border: 1px solid #ddd6ca; border-radius: 9px; }
QToolBar::separator { background: #ddd6ca; width: 1px; margin: 4px; }
QProgressBar { border: 1px solid #ddd6ca; border-radius: 4px; text-align: center; }
QProgressBar::chunk { background: #d97f00; border-radius: 3px; })ZEXORA");
}
QString BrightTheme::tooltip()
{
    return QString();
}
