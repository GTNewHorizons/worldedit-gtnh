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

package com.sk89q.worldedit.forge.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;

import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import com.sk89q.worldedit.forge.preview.SchematicFileEntry;
import com.sk89q.worldedit.forge.preview.client.ClientPreviewManager;
import com.sk89q.worldedit.session.PreviewSyncHandler;

/**
 * Scrollable, searchable browser window to pick a schematic file and launch its 3D preview.
 */
public class GuiSchematicBrowser extends GuiScreen {

    private static final int ROW_HEIGHT = 16;

    private static final int BTN_CLOSE = 0;
    private static final int BTN_LOAD = 1;
    private static final int BTN_CLIPBOARD = 2;
    private static final int BTN_REFRESH = 3;
    private static final int BTN_CONTROLS = 4;
    private static final int BTN_COPY_SEL = 5;

    private GuiTextField searchField;
    private GuiButton loadButton;
    private GuiButton copySelButton;
    private GuiButton clipboardButton;
    private GuiButton controlsButton;

    private int panelLeft;
    private int panelTop;
    private int panelWidth;
    private int panelHeight;
    private int listLeft;
    private int listTop;
    private int listWidth;
    private int listHeight;

    private final List<SchematicFileEntry> filteredEntries = new ArrayList<SchematicFileEntry>();
    private String lastQuery = "";
    private int knownListVersion = -1;
    private int selectedIndex = -1;
    private int scrollOffset = 0;
    private long lastClickTime = 0L;
    private int lastClickedIndex = -1;

    @Override
    @SuppressWarnings("unchecked")
    public void initGui() {
        Keyboard.enableRepeatEvents(true);
        this.buttonList.clear();

        panelWidth = Math.min(368, this.width - 16);
        panelHeight = Math.min(224, this.height - 16);
        panelLeft = (this.width - panelWidth) / 2;
        panelTop = (this.height - panelHeight) / 2;

        listLeft = panelLeft + 8;
        listTop = panelTop + 44;
        listWidth = panelWidth - 16;
        listHeight = panelHeight - 76;

        String prevSearch = searchField != null ? searchField.getText() : lastQuery;
        searchField = new GuiTextField(this.fontRendererObj, panelLeft + 8, panelTop + 21, panelWidth - 74, 16);
        searchField.setMaxStringLength(128);
        searchField.setFocused(true);
        searchField.setText(prevSearch);

        this.buttonList.add(new GuiButton(BTN_REFRESH, panelLeft + panelWidth - 62, panelTop + 20, 54, 18, "Refresh"));

        int bottomY = panelTop + panelHeight - 24;
        int avail = panelWidth - 16;
        int wLoad = 86;
        int wCopy = 66;
        int wClip = 62;
        int wCtrl = 56;
        int wClose = Math.max(44, avail - wLoad - wCopy - wClip - wCtrl - 16);
        int x = panelLeft + 8;

        this.buttonList.add(loadButton = new GuiButton(BTN_LOAD, x, bottomY, wLoad, 18, "Load & Preview"));
        x += wLoad + 4;
        this.buttonList.add(copySelButton = new GuiButton(BTN_COPY_SEL, x, bottomY, wCopy, 18, "Copy Wand"));
        x += wCopy + 4;
        this.buttonList.add(clipboardButton = new GuiButton(BTN_CLIPBOARD, x, bottomY, wClip, 18, "Clipboard"));
        x += wClip + 4;
        this.buttonList.add(controlsButton = new GuiButton(BTN_CONTROLS, x, bottomY, wCtrl, 18, "Controls"));
        x += wCtrl + 4;
        this.buttonList.add(new GuiButton(BTN_CLOSE, x, bottomY, wClose, 18, "Close"));

        knownListVersion = -1;
        ClientPreviewManager.getInstance()
            .requestSchematicList();
        refreshFilterIfNeeded();
        updateButtonStates();
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
    }

    @Override
    public void updateScreen() {
        if (searchField != null) {
            searchField.updateCursorCounter();
        }
        refreshFilterIfNeeded();
        updateButtonStates();
    }

    private void refreshFilterIfNeeded() {
        ClientPreviewManager manager = ClientPreviewManager.getInstance();
        String query = searchField != null ? searchField.getText() : "";
        int version = manager.getSchematicListVersion();
        if (version == knownListVersion && query.equals(lastQuery)) {
            return;
        }

        String previousSelected = selectedIndex >= 0 && selectedIndex < filteredEntries.size()
            ? filteredEntries.get(selectedIndex)
                .getRelativeName()
            : null;

        knownListVersion = version;
        lastQuery = query;
        filteredEntries.clear();

        String needle = query.trim()
            .toLowerCase(Locale.ROOT);
        for (SchematicFileEntry entry : manager.getSchematics()) {
            if (needle.isEmpty() || entry.getRelativeName()
                .toLowerCase(Locale.ROOT)
                .contains(needle)) {
                filteredEntries.add(entry);
            }
        }

        selectedIndex = -1;
        if (previousSelected != null) {
            for (int i = 0; i < filteredEntries.size(); i++) {
                if (filteredEntries.get(i)
                    .getRelativeName()
                    .equals(previousSelected)) {
                    selectedIndex = i;
                    break;
                }
            }
        }
        if (selectedIndex == -1 && !filteredEntries.isEmpty()) {
            selectedIndex = 0;
        }
        clampScroll();
    }

    private void updateButtonStates() {
        ClientPreviewManager manager = ClientPreviewManager.getInstance();
        loadButton.enabled = manager.isSchematicsPermitted() && selectedIndex >= 0
            && selectedIndex < filteredEntries.size();
        copySelButton.enabled = manager.hasSelection();
        clipboardButton.enabled = manager.hasClipboard();
        controlsButton.enabled = manager.hasActivePreview() || manager.isLoading();
    }

    private int visibleRows() {
        return Math.max(1, listHeight / ROW_HEIGHT);
    }

    private int maxScroll() {
        return Math.max(0, filteredEntries.size() - visibleRows());
    }

    private void clampScroll() {
        scrollOffset = Math.max(0, Math.min(scrollOffset, maxScroll()));
    }

    private void ensureSelectedVisible() {
        if (selectedIndex < 0) {
            return;
        }
        if (selectedIndex < scrollOffset) {
            scrollOffset = selectedIndex;
        } else if (selectedIndex >= scrollOffset + visibleRows()) {
            scrollOffset = selectedIndex - visibleRows() + 1;
        }
        clampScroll();
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        ClientPreviewManager manager = ClientPreviewManager.getInstance();
        switch (button.id) {
            case BTN_CLOSE:
                this.mc.displayGuiScreen(null);
                break;
            case BTN_LOAD:
                loadSelected();
                break;
            case BTN_COPY_SEL:
                if (manager.hasSelection()) {
                    manager.copySelectionAndPreview();
                    manager.openGui(PreviewSyncHandler.GUI_CONTROL);
                }
                break;
            case BTN_CLIPBOARD:
                if (manager.hasClipboard()) {
                    manager.previewCurrentClipboard();
                    manager.openGui(PreviewSyncHandler.GUI_CONTROL);
                }
                break;
            case BTN_REFRESH:
                manager.requestSchematicList();
                break;
            case BTN_CONTROLS:
                if (manager.hasActivePreview() || manager.isLoading()) {
                    manager.openGui(PreviewSyncHandler.GUI_CONTROL);
                }
                break;
            default:
                break;
        }
    }

    private void loadSelected() {
        ClientPreviewManager manager = ClientPreviewManager.getInstance();
        if (!manager.isSchematicsPermitted()) {
            return;
        }
        if (selectedIndex >= 0 && selectedIndex < filteredEntries.size()) {
            SchematicFileEntry entry = filteredEntries.get(selectedIndex);
            manager.loadSchematic(entry.getRelativeName());
            this.mc.displayGuiScreen(null);
        }
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) {
        if (keyCode == Keyboard.KEY_ESCAPE) {
            this.mc.displayGuiScreen(null);
            return;
        }
        if (searchField != null && searchField.textboxKeyTyped(typedChar, keyCode)) {
            refreshFilterIfNeeded();
            updateButtonStates();
            return;
        }
        if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER) {
            loadSelected();
            return;
        }
        if (keyCode == Keyboard.KEY_DOWN && !filteredEntries.isEmpty()) {
            selectedIndex = Math.min(filteredEntries.size() - 1, selectedIndex + 1);
            ensureSelectedVisible();
            updateButtonStates();
            return;
        }
        if (keyCode == Keyboard.KEY_UP && !filteredEntries.isEmpty()) {
            selectedIndex = Math.max(0, selectedIndex - 1);
            ensureSelectedVisible();
            updateButtonStates();
            return;
        }
        super.keyTyped(typedChar, keyCode);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) {
        super.mouseClicked(mouseX, mouseY, mouseButton);
        if (searchField != null) {
            searchField.mouseClicked(mouseX, mouseY, mouseButton);
        }

        if (mouseButton == 0 && mouseX >= listLeft
            && mouseX < listLeft + listWidth - 6
            && mouseY >= listTop
            && mouseY < listTop + listHeight) {
            int row = (mouseY - listTop) / ROW_HEIGHT;
            int idx = scrollOffset + row;
            if (idx >= 0 && idx < filteredEntries.size()) {
                long now = System.currentTimeMillis();
                if (idx == lastClickedIndex && (now - lastClickTime) < 350L) {
                    selectedIndex = idx;
                    loadSelected();
                    return;
                }
                selectedIndex = idx;
                lastClickedIndex = idx;
                lastClickTime = now;
                updateButtonStates();
            }
        }
    }

    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0) {
            scrollOffset += wheel > 0 ? -1 : 1;
            clampScroll();
        }
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        refreshFilterIfNeeded();

        drawRect(panelLeft, panelTop, panelLeft + panelWidth, panelTop + panelHeight, 0xD012161E);
        drawHorizontalLine(panelLeft, panelLeft + panelWidth - 1, panelTop, 0xFF3A8FB7);
        drawHorizontalLine(panelLeft, panelLeft + panelWidth - 1, panelTop + panelHeight - 1, 0xFF3A8FB7);
        drawVerticalLine(panelLeft, panelTop, panelTop + panelHeight - 1, 0xFF3A8FB7);
        drawVerticalLine(panelLeft + panelWidth - 1, panelTop, panelTop + panelHeight - 1, 0xFF3A8FB7);

        this.fontRendererObj.drawStringWithShadow("WorldEdit Schematic Viewer", panelLeft + 8, panelTop + 7, 0x7FE3FF);

        ClientPreviewManager manager = ClientPreviewManager.getInstance();
        String countText = manager.isSchematicListLoaded() ? filteredEntries.size() + " / "
            + manager.getSchematics()
                .size()
            : "Loading...";
        int countWidth = this.fontRendererObj.getStringWidth(countText);
        this.fontRendererObj
            .drawStringWithShadow(countText, panelLeft + panelWidth - countWidth - 8, panelTop + 7, 0xAAAAAA);

        if (searchField != null) {
            searchField.drawTextBox();
            if (searchField.getText()
                .isEmpty() && !searchField.isFocused()) {
                this.fontRendererObj
                    .drawString("Search schematics...", searchField.xPosition + 4, searchField.yPosition + 4, 0x777777);
            }
        }

        drawRect(listLeft, listTop, listLeft + listWidth, listTop + listHeight, 0xAA0A0D12);

        if (!manager.isSchematicListLoaded()) {
            drawCenteredString(
                this.fontRendererObj,
                "Loading schematics from server...",
                listLeft + listWidth / 2,
                listTop + listHeight / 2 - 4,
                0xBBBBBB);
        } else if (!manager.isSchematicsPermitted()) {
            drawCenteredString(
                this.fontRendererObj,
                "You don't have permission to load schematics.",
                listLeft + listWidth / 2,
                listTop + listHeight / 2 - 4,
                0xFF6666);
        } else if (filteredEntries.isEmpty()) {
            String emptyMsg = manager.getSchematics()
                .isEmpty() ? "No .schematic files in " + manager.getSaveDirHint() : "No matching schematics.";
            drawCenteredString(
                this.fontRendererObj,
                emptyMsg,
                listLeft + listWidth / 2,
                listTop + listHeight / 2 - 4,
                0x999999);
        } else {
            int visible = visibleRows();
            int textAreaWidth = listWidth - 12;
            for (int row = 0; row < visible; row++) {
                int idx = scrollOffset + row;
                if (idx >= filteredEntries.size()) {
                    break;
                }
                int rowTop = listTop + row * ROW_HEIGHT;
                int rowBottom = rowTop + ROW_HEIGHT;
                boolean selected = idx == selectedIndex;
                boolean hovered = mouseX >= listLeft && mouseX < listLeft + listWidth - 6
                    && mouseY >= rowTop
                    && mouseY < rowBottom;

                if (selected) {
                    drawRect(listLeft + 1, rowTop + 1, listLeft + listWidth - 7, rowBottom - 1, 0xCC225577);
                } else if (hovered) {
                    drawRect(listLeft + 1, rowTop + 1, listLeft + listWidth - 7, rowBottom - 1, 0x66334455);
                }

                SchematicFileEntry entry = filteredEntries.get(idx);
                String sizeText = formatBytes(entry.getSizeBytes());
                int sizeWidth = this.fontRendererObj.getStringWidth(sizeText);
                int maxNameWidth = Math.max(40, textAreaWidth - sizeWidth - 12);
                String displayName = this.fontRendererObj.trimStringToWidth(entry.getRelativeName(), maxNameWidth);
                if (displayName.length() < entry.getRelativeName()
                    .length() && displayName.length() > 3) {
                    displayName = displayName.substring(0, displayName.length() - 3) + "...";
                }

                this.fontRendererObj
                    .drawStringWithShadow(displayName, listLeft + 5, rowTop + 4, selected ? 0xFFFFFF : 0xDDDDDD);
                this.fontRendererObj
                    .drawStringWithShadow(sizeText, listLeft + listWidth - 10 - sizeWidth, rowTop + 4, 0x99AABB);
            }

            if (maxScroll() > 0) {
                int trackX = listLeft + listWidth - 5;
                drawRect(trackX, listTop + 1, trackX + 4, listTop + listHeight - 1, 0x66000000);
                int thumbH = Math.max(14, (listHeight * visible) / filteredEntries.size());
                int thumbY = listTop + 1 + ((listHeight - 2 - thumbH) * scrollOffset) / maxScroll();
                drawRect(trackX, thumbY, trackX + 4, thumbY + thumbH, 0xFF55AACC);
            }
        }

        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024L) {
            return bytes + " B";
        }
        if (bytes < 1024L * 1024L) {
            return String.format(Locale.ROOT, "%.1f KB", bytes / 1024.0D);
        }
        return String.format(Locale.ROOT, "%.2f MB", bytes / (1024.0D * 1024.0D));
    }
}
