// SPDX-License-Identifier: GPL-3.0-only
#pragma once

#include <QByteArray>
#include <QList>

namespace Zexora {

inline QByteArray releaseDigest(const QByteArray& manifest, const QByteArray& filename)
{
    QByteArray digest;
    for (auto line : manifest.split('\n')) {
        if (line.endsWith('\r'))
            line.chop(1);
        if (line.size() < 66 || line[64] != ' ' || (line[65] != ' ' && line[65] != '*') || line.mid(66) != filename)
            continue;
        if (!digest.isEmpty())
            return {};
        const auto hex = line.first(64).toLower();
        const auto bytes = QByteArray::fromHex(hex);
        if (bytes.size() != 32 || bytes.toHex() != hex)
            return {};
        digest = bytes;
    }
    return digest;
}

}
