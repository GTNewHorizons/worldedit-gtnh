/*
 * WorldEdit, a Minecraft world manipulation toolkit
 * Copyright (C) sk89q <http://www.sk89q.com>
 * Copyright (C) WorldEdit team and contributors
 * This program is free software: you can redistribute it and/or modify it
 * under the terms of the GNU Lesser General Public License as published by the
 * Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 * This program is distributed in the hope that it will be useful, but WITHOUT
 * ANY WARRANTY; without even the implied warranty of MERCHANTABILITY or
 * FITNESS FOR A PARTICULAR PURPOSE. See the GNU Lesser General Public License
 * for more details.
 * You should have received a copy of the GNU Lesser General Public License
 * along with this program. If not, see <http://www.gnu.org/licenses/>.
 */

package com.sk89q.worldedit.session;

import com.sk89q.worldedit.LocalSession;
import com.sk89q.worldedit.entity.Player;

/**
 * Bridges platform-agnostic WorldEdit commands and session changes to platform-specific client preview syncing.
 */
public interface PreviewSyncHandler {

    int GUI_SMART = 0;
    int GUI_BROWSER = 1;
    int GUI_CONTROL = 2;

    PreviewSyncHandler NOOP = new PreviewSyncHandler() {

        @Override
        public void syncFullPreview(Player player, LocalSession session) {}

        @Override
        public void syncPreviewAnchor(Player player, LocalSession session) {}

        @Override
        public void clearClientPreview(Player player) {}

        @Override
        public void openPreviewGui(Player player, int guiMode) {}
    };

    void syncFullPreview(Player player, LocalSession session);

    void syncPreviewAnchor(Player player, LocalSession session);

    void clearClientPreview(Player player);

    void openPreviewGui(Player player, int guiMode);
}
