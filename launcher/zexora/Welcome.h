// SPDX-License-Identifier: GPL-3.0-only
#pragma once

class QWidget;

enum class ZexoraWelcomeChoice { Later, Account, Instance };

// Shows the first-run welcome with three steps and returns the action the person picked.
ZexoraWelcomeChoice zexoraWelcome(QWidget* parent);
