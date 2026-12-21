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

package com.sk89q.worldedit;

import static com.google.common.base.Preconditions.checkNotNull;

import java.util.Calendar;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.Map;
import java.util.TimeZone;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.annotation.Nullable;

import com.sk89q.jchronic.Chronic;
import com.sk89q.jchronic.Options;
import com.sk89q.jchronic.utils.Span;
import com.sk89q.jchronic.utils.Time;
import com.sk89q.worldedit.command.tool.BlockTool;
import com.sk89q.worldedit.command.tool.BrushTool;
import com.sk89q.worldedit.command.tool.InvalidToolBindException;
import com.sk89q.worldedit.command.tool.SinglePickaxe;
import com.sk89q.worldedit.command.tool.Tool;
import com.sk89q.worldedit.entity.Player;
import com.sk89q.worldedit.extension.platform.Actor;
import com.sk89q.worldedit.extent.inventory.BlockBag;
import com.sk89q.worldedit.function.mask.Mask;
import com.sk89q.worldedit.internal.cui.CUIEvent;
import com.sk89q.worldedit.internal.cui.CUIRegion;
import com.sk89q.worldedit.internal.cui.SelectionShapeEvent;
import com.sk89q.worldedit.regions.Region;
import com.sk89q.worldedit.regions.RegionSelector;
import com.sk89q.worldedit.regions.selector.CuboidRegionSelector;
import com.sk89q.worldedit.regions.selector.RegionSelectorType;
import com.sk89q.worldedit.session.ClipboardHolder;
import com.sk89q.worldedit.session.SchematicPreviewState;
import com.sk89q.worldedit.session.request.Request;
import com.sk89q.worldedit.world.World;
import com.sk89q.worldedit.world.snapshot.Snapshot;

/**
 * Stores session information.
 */
public class LocalSession {

    public transient static int MAX_HISTORY_SIZE = 15;
    /**
     * The most changed blocks the undo history may hold in total, or -1 for no limit. The newest edit is
     * always kept, however large.
     */
    public transient static int MAX_HISTORY_BLOCKS = 10000000;

    // Non-session related fields
    private transient LocalConfiguration config;
    private transient final AtomicBoolean dirty = new AtomicBoolean();

    // Session related
    private transient RegionSelector selector = new CuboidRegionSelector();
    private transient boolean placeAtPos1 = false;
    private transient LinkedList<EditSession> history = new LinkedList<EditSession>();
    private transient int historyPointer = 0;
    private transient ClipboardHolder clipboard;
    private transient String clipboardName;
    private transient SchematicPreviewState previewState;
    private transient ClipboardHolder dismissedPreviewClipboard;
    private transient int previewRevisionCounter;
    private transient int clipboardRequests;
    private transient int loadingRequest;
    private transient int copyingRequest;
    private transient int historyHolds;
    private transient boolean superPickaxe = false;
    private transient BlockTool pickaxeMode = new SinglePickaxe();
    private transient Map<Integer, Tool> tools = new HashMap<Integer, Tool>();
    private transient int maxBlocksChanged = -1;
    private transient Snapshot snapshot;
    private transient boolean hasCUISupport = false;
    private transient int cuiVersion = -1;
    private transient boolean fastMode = false;
    private transient Mask mask;
    private transient TimeZone timezone = TimeZone.getDefault();

    // Saved properties
    private RegionSelectorType defaultSelector;

    /**
     * Construct the object.
     *
     * <p>
     * {@link #setConfiguration(LocalConfiguration)} should be called
     * later with configuration.
     * </p>
     */
    public LocalSession() {}

    /**
     * Construct the object.
     *
     * @param config the configuration
     */
    public LocalSession(@Nullable LocalConfiguration config) {
        this.config = config;
    }

    /**
     * Set the configuration.
     *
     * @param config the configuration
     */
    public void setConfiguration(LocalConfiguration config) {
        checkNotNull(config);
        this.config = config;
    }

    /**
     * Called on post load of the session from persistent storage.
     */
    public void postLoad() {
        if (defaultSelector != null) {
            this.selector = defaultSelector.createSelector();
        }
    }

    /**
     * Get whether this session is "dirty" and has changes that needs to
     * be committed.
     *
     * @return true if dirty
     */
    public boolean isDirty() {
        return dirty.get();
    }

    /**
     * Set this session as dirty.
     */
    private void setDirty() {
        dirty.set(true);
    }

    /**
     * Get whether this session is "dirty" and has changes that needs to
     * be committed, and reset it to {@code false}.
     *
     * @return true if the dirty value was {@code true}
     */
    public boolean compareAndResetDirty() {
        return dirty.compareAndSet(true, false);
    }

    /**
     * Get the session's timezone.
     *
     * @return the timezone
     */
    public TimeZone getTimeZone() {
        return timezone;
    }

    /**
     * Set the session's timezone.
     *
     * @param timezone the user's timezone
     */
    public void setTimezone(TimeZone timezone) {
        checkNotNull(timezone);
        this.timezone = timezone;
    }

    /**
     * Clear history.
     */
    public void clearHistory() {
        history.clear();
        historyPointer = 0;
    }

    /**
     * Remember an edit session for the undo history. If the history maximum
     * size is reached, old edit sessions will be discarded.
     *
     * @param editSession the edit session
     */
    public void remember(EditSession editSession) {
        checkNotNull(editSession);

        // Don't store anything if no changes were made
        if (editSession.size() == 0) return;

        // Destroy any sessions after this undo point
        while (historyPointer < history.size()) {
            history.remove(historyPointer);
        }
        history.add(editSession);
        while (history.size() > MAX_HISTORY_SIZE) {
            history.remove(0);
        }
        if (MAX_HISTORY_BLOCKS >= 0) {
            long total = 0;
            for (EditSession remembered : history) {
                total += remembered.size();
            }
            while (history.size() > 1 && total > MAX_HISTORY_BLOCKS) {
                total -= history.remove(0)
                    .size();
            }
        }
        historyPointer = history.size();
    }

    /**
     * Step back through the history. The caller has to run the undo itself, using an edit session from
     * {@link #createHistorySession(EditSession, BlockBag, Player)}.
     *
     * @return the edit session to undo, or null if there is nothing left to undo
     */
    @Nullable
    public EditSession stepBack() {
        --historyPointer;
        if (historyPointer >= 0) {
            return history.get(historyPointer);
        }
        historyPointer = 0;
        return null;
    }

    /**
     * Step forward through the history. The caller has to run the redo itself, using an edit session
     * from {@link #createHistorySession(EditSession, BlockBag, Player)}.
     *
     * @return the edit session to redo, or null if there is nothing left to redo
     */
    @Nullable
    public EditSession stepForward() {
        if (historyPointer < history.size()) {
            return history.get(historyPointer++);
        }
        return null;
    }

    /**
     * Give back the place that {@link #stepBack()} took, for an undo that was cancelled. The edit then
     * counts as not undone, and undoing it again finishes whatever part of it was already undone.
     */
    public void cancelStepBack() {
        if (historyPointer < history.size()) {
            ++historyPointer;
        }
    }

    /**
     * Give back the place that {@link #stepForward()} took, for a redo that was cancelled. The edit
     * then counts as not redone, and redoing it again finishes whatever part of it was already redone.
     */
    public void cancelStepForward() {
        if (historyPointer > 0) {
            --historyPointer;
        }
    }

    /**
     * Create the edit session that an undo or redo of the given edit session writes to.
     *
     * @param source   the edit session being undone or redone
     * @param blockBag the block bag to use, or null to use none
     * @param player   the player
     * @return the new edit session
     */
    public EditSession createHistorySession(EditSession source, @Nullable BlockBag blockBag, Player player) {
        checkNotNull(source);
        checkNotNull(player);
        EditSession editSession = WorldEdit.getInstance()
            .getEditSessionFactory()
            .getEditSession(source.getWorld(), -1, blockBag, player);
        editSession.enableQueue();
        editSession.setFastMode(fastMode);
        return editSession;
    }

    /**
     * Get the default region selector.
     *
     * @return the default region selector
     */
    public RegionSelectorType getDefaultRegionSelector() {
        return defaultSelector;
    }

    /**
     * Set the default region selector.
     *
     * @param defaultSelector the default region selector
     */
    public void setDefaultRegionSelector(RegionSelectorType defaultSelector) {
        checkNotNull(defaultSelector);
        this.defaultSelector = defaultSelector;
        setDirty();
    }

    /**
     * Get the region selector for defining the selection. If the selection
     * was defined for a different world, the old selection will be discarded.
     *
     * @param world the world
     * @return position the position
     */
    public RegionSelector getRegionSelector(World world) {
        checkNotNull(world);
        if (selector.getWorld() == null || !selector.getWorld()
            .equals(world)) {
            selector.setWorld(world);
            selector.clear();
        }
        return selector;
    }

    /**
     * Set the region selector.
     *
     * @param world    the world
     * @param selector the selector
     */
    public void setRegionSelector(World world, RegionSelector selector) {
        checkNotNull(world);
        checkNotNull(selector);
        selector.setWorld(world);
        this.selector = selector;
    }

    /**
     * Returns true if the region is fully defined for the specified world.
     *
     * @param world the world
     * @return true if a region selection is defined
     */
    public boolean isSelectionDefined(World world) {
        checkNotNull(world);
        if (selector.getIncompleteRegion()
            .getWorld() == null
            || !selector.getIncompleteRegion()
                .getWorld()
                .equals(world)) {
            return false;
        }
        return selector.isDefined();
    }

    /**
     * Get the selection region. If you change the region, you should
     * call learnRegionChanges(). If the selection is defined in
     * a different world, the {@code IncompleteRegionException}
     * exception will be thrown.
     *
     * @param world the world
     * @return a region
     * @throws IncompleteRegionException if no region is selected
     */
    public Region getSelection(World world) throws IncompleteRegionException {
        checkNotNull(world);
        if (selector.getIncompleteRegion()
            .getWorld() == null
            || !selector.getIncompleteRegion()
                .getWorld()
                .equals(world)) {
            throw new IncompleteRegionException();
        }
        return selector.getRegion();
    }

    /**
     * Get the selection world.
     *
     * @return the the world of the selection
     */
    public World getSelectionWorld() {
        return selector.getIncompleteRegion()
            .getWorld();
    }

    /**
     * Gets the clipboard.
     *
     * @return clipboard
     * @throws EmptyClipboardException thrown if no clipboard is set
     */
    public ClipboardHolder getClipboard() throws EmptyClipboardException {
        if (clipboard == null) {
            throw new EmptyClipboardException();
        }
        return clipboard;
    }

    /**
     * Sets the clipboard.
     *
     * <p>
     * Pass {@code null} to clear the clipboard.
     * </p>
     *
     * @param clipboard the clipboard, or null if the clipboard is to be cleared
     */
    public void setClipboard(@Nullable ClipboardHolder clipboard) {
        this.clipboard = clipboard;
        this.dismissedPreviewClipboard = null;
        if (clipboard == null) {
            clearPreview();
            this.clipboardName = null;
        }
    }

    /**
     * Gets the active schematic preview state, or {@code null} if none has been initialized.
     */
    @Nullable
    public SchematicPreviewState getPreviewState() {
        return previewState;
    }

    /**
     * Sets the schematic preview state.
     */
    public void setPreviewState(@Nullable SchematicPreviewState previewState) {
        this.previewState = previewState;
    }

    /**
     * Returns {@code true} if this session has a clipboard and an active preview.
     */
    public boolean hasActivePreview() {
        return previewState != null && previewState.isActive() && clipboard != null;
    }

    /**
     * Deactivates and clears any active schematic preview.
     */
    public void clearPreview() {
        if (previewState != null) {
            previewState.setActive(false);
            previewState.setRevision(nextPreviewRevision());
        }
        previewState = null;
    }

    /**
     * Clears the active preview and remembers that the current clipboard was explicitly dismissed (e.g. via GUI X
     * or after {@code //build}) so pressing {@code V} does not resurrect it until a new clipboard is loaded/copied.
     */
    public void dismissPreview() {
        clearPreview();
        this.dismissedPreviewClipboard = this.clipboard;
    }

    /**
     * Returns {@code true} if the current clipboard's preview was explicitly dismissed.
     */
    public boolean isPreviewDismissed() {
        return this.clipboard != null && this.dismissedPreviewClipboard == this.clipboard;
    }

    /**
     * Allocates a strictly increasing preview revision number for this session.
     */
    public int nextPreviewRevision() {
        return ++previewRevisionCounter;
    }

    /**
     * Gets the display name of the current clipboard (such as the loaded schematic name).
     */
    @Nullable
    public String getClipboardName() {
        return clipboardName;
    }

    /**
     * Sets the display name of the current clipboard.
     */
    public void setClipboardName(@Nullable String clipboardName) {
        this.clipboardName = clipboardName;
    }

    /**
     * Start a command that will replace the clipboard, such as //copy or a schematic load. Commands can
     * finish out of order once queued, so only the latest one started may still set the clipboard.
     *
     * @return the request's number, for {@link #isLatestClipboardRequest(int)}
     */
    public int nextClipboardRequest() {
        return ++clipboardRequests;
    }

    /**
     * Whether no other clipboard command has started since the given one.
     *
     * @param request the number {@link #nextClipboardRequest()} gave
     * @return true if it is the latest
     */
    public boolean isLatestClipboardRequest(int request) {
        return request == clipboardRequests;
    }

    /**
     * Whether the clipboard is waiting for a schematic that is still loading, because the latest
     * clipboard command is that load.
     *
     * @return true if one is loading
     */
    public boolean isLoadingClipboard() {
        return loadingRequest != 0 && loadingRequest == clipboardRequests;
    }

    /**
     * Note that a schematic load started.
     *
     * @param request the load's number from {@link #nextClipboardRequest()}
     */
    public void startLoadingClipboard(int request) {
        loadingRequest = request;
    }

    /**
     * Note that a schematic load finished, however it ended.
     *
     * @param request the load's number from {@link #nextClipboardRequest()}
     */
    public void finishLoadingClipboard(int request) {
        if (loadingRequest == request) {
            loadingRequest = 0;
        }
    }

    /**
     * Whether the clipboard is currently being populated by a queued {@code //copy} or {@code //cut}.
     */
    public boolean isCopyingClipboard() {
        return copyingRequest != 0 && copyingRequest == clipboardRequests;
    }

    /**
     * Note that a queued copy/cut started populating the clipboard.
     */
    public void startCopyingClipboard(int request) {
        copyingRequest = request;
    }

    /**
     * Note that a queued copy/cut finished, however it ended.
     */
    public void finishCopyingClipboard(int request) {
        if (copyingRequest == request) {
            copyingRequest = 0;
        }
    }

    /**
     * Reserve the history while another player's undo or redo of it is queued, so that this session's
     * owner can't change it in the meantime. Each call needs a matching {@link #releaseHistory()}.
     */
    public void holdHistory() {
        historyHolds++;
    }

    /**
     * Give back a reservation from {@link #holdHistory()}.
     */
    public void releaseHistory() {
        if (historyHolds > 0) {
            historyHolds--;
        }
    }

    /**
     * Whether another player's undo or redo of this history is queued.
     *
     * @return true if the history is reserved
     */
    public boolean isHistoryHeld() {
        return historyHolds > 0;
    }

    /**
     * Get the maximum number of blocks that can be changed in an edit session.
     *
     * @return block change limit
     */
    public int getBlockChangeLimit() {
        return maxBlocksChanged;
    }

    /**
     * Set the maximum number of blocks that can be changed.
     *
     * @param maxBlocksChanged the maximum number of blocks changed
     */
    public void setBlockChangeLimit(int maxBlocksChanged) {
        this.maxBlocksChanged = maxBlocksChanged;
    }

    /**
     * Checks whether the super pick axe is enabled.
     *
     * @return status
     */
    public boolean hasSuperPickAxe() {
        return superPickaxe;
    }

    /**
     * Enable super pick axe.
     */
    public void enableSuperPickAxe() {
        superPickaxe = true;
    }

    /**
     * Disable super pick axe.
     */
    public void disableSuperPickAxe() {
        superPickaxe = false;
    }

    /**
     * Toggle the super pick axe.
     *
     * @return whether the super pick axe is now enabled
     */
    public boolean toggleSuperPickAxe() {
        superPickaxe = !superPickaxe;
        return superPickaxe;
    }

    /**
     * Get the position use for commands that take a center point
     * (i.e. //forestgen, etc.).
     *
     * @param player the player
     * @return the position to use
     * @throws IncompleteRegionException thrown if a region is not fully selected
     */
    public Vector getPlacementPosition(Player player) throws IncompleteRegionException {
        checkNotNull(player);
        if (!placeAtPos1) {
            return player.getBlockIn();
        }

        return selector.getPrimaryPosition();
    }

    /**
     * Toggle placement position.
     *
     * @return whether "place at position 1" is now enabled
     */
    public boolean togglePlacementPosition() {
        placeAtPos1 = !placeAtPos1;
        return placeAtPos1;
    }

    /**
     * Get the snapshot that has been selected.
     *
     * @return the snapshot
     */
    @Nullable
    public Snapshot getSnapshot() {
        return snapshot;
    }

    /**
     * Select a snapshot.
     *
     * @param snapshot a snapshot
     */
    public void setSnapshot(@Nullable Snapshot snapshot) {
        this.snapshot = snapshot;
    }

    /**
     * Get the assigned block tool.
     *
     * @return the super pickaxe tool mode
     */
    public BlockTool getSuperPickaxe() {
        return pickaxeMode;
    }

    /**
     * Set the super pick axe tool.
     *
     * @param tool the tool to set
     */
    public void setSuperPickaxe(BlockTool tool) {
        checkNotNull(tool);
        this.pickaxeMode = tool;
    }

    /**
     * Get the tool assigned to the item.
     *
     * @param item the item type ID
     * @return the tool, which may be {@link null}
     */
    @Nullable
    public Tool getTool(int item) {
        return tools.get(item);
    }

    /**
     * Get the brush tool assigned to the item. If there is no tool assigned
     * or the tool is not assigned, the slot will be replaced with the
     * brush tool.
     *
     * @param item the item type ID
     * @return the tool, or {@code null}
     * @throws InvalidToolBindException if the item can't be bound to that item
     */
    public BrushTool getBrushTool(int item) throws InvalidToolBindException {
        Tool tool = getTool(item);

        if (tool == null || !(tool instanceof BrushTool)) {
            tool = new BrushTool("worldedit.brush.sphere");
            setTool(item, tool);
        }

        return (BrushTool) tool;
    }

    /**
     * Set the tool.
     *
     * @param item the item type ID
     * @param tool the tool to set, which can be {@code null}
     * @throws InvalidToolBindException if the item can't be bound to that item
     */
    public void setTool(int item, @Nullable Tool tool) throws InvalidToolBindException {
        if (item > 0 && item < 255) {
            throw new InvalidToolBindException(item, "Blocks can't be used");
        } else if (config.wandItem > 0 && item == config.wandItem) {
            throw new InvalidToolBindException(item, "Already used for the wand");
        } else if (config.navigationWand > 0 && item == config.navigationWand) {
            throw new InvalidToolBindException(item, "Already used for the navigation wand");
        }

        this.tools.put(item, tool);
    }

    /**
     * Dispatch a CUI event but only if the actor has CUI support.
     *
     * @param actor the actor
     * @param event the event
     */
    public void dispatchCUIEvent(Actor actor, CUIEvent event) {
        checkNotNull(actor);
        checkNotNull(event);

        if (hasCUISupport) {
            actor.dispatchCUIEvent(event);
        }
    }

    /**
     * Dispatch the initial setup CUI messages.
     *
     * @param actor the actor
     */
    public void dispatchCUISetup(Actor actor) {
        if (selector != null) {
            dispatchCUISelection(actor);
        }
    }

    /**
     * Send the selection information.
     *
     * @param actor the actor
     */
    public void dispatchCUISelection(Actor actor) {
        checkNotNull(actor);

        if (!hasCUISupport) {
            return;
        }

        if (selector instanceof CUIRegion) {
            CUIRegion tempSel = (CUIRegion) selector;

            if (tempSel.getProtocolVersion() > cuiVersion) {
                actor.dispatchCUIEvent(new SelectionShapeEvent(tempSel.getLegacyTypeID()));
                tempSel.describeLegacyCUI(this, actor);
            } else {
                actor.dispatchCUIEvent(new SelectionShapeEvent(tempSel.getTypeID()));
                tempSel.describeCUI(this, actor);
            }

        }
    }

    /**
     * Describe the selection to the CUI actor.
     *
     * @param actor the actor
     */
    public void describeCUI(Actor actor) {
        checkNotNull(actor);

        if (!hasCUISupport) {
            return;
        }

        if (selector instanceof CUIRegion) {
            CUIRegion tempSel = (CUIRegion) selector;

            if (tempSel.getProtocolVersion() > cuiVersion) {
                tempSel.describeLegacyCUI(this, actor);
            } else {
                tempSel.describeCUI(this, actor);
            }

        }
    }

    /**
     * Handle a CUI initialization message.
     *
     * @param text the message
     */
    public void handleCUIInitializationMessage(String text) {
        checkNotNull(text);

        String[] split = text.split("\\|");
        if (split.length > 1 && split[0].equalsIgnoreCase("v")) { // enough fields and right message
            setCUISupport(true);
            try {
                setCUIVersion(Integer.parseInt(split[1]));
            } catch (NumberFormatException e) {
                WorldEdit.logger.warning("Error while reading CUI init message: " + e.getMessage());
            }
        }
    }

    /**
     * Gets the status of CUI support.
     *
     * @return true if CUI is enabled
     */
    public boolean hasCUISupport() {
        return hasCUISupport;
    }

    /**
     * Sets the status of CUI support.
     *
     * @param support true if CUI is enabled
     */
    public void setCUISupport(boolean support) {
        hasCUISupport = support;
    }

    /**
     * Gets the client's CUI protocol version
     *
     * @return the CUI version
     */
    public int getCUIVersion() {
        return cuiVersion;
    }

    /**
     * Sets the client's CUI protocol version
     *
     * @param cuiVersion the CUI version
     */
    public void setCUIVersion(int cuiVersion) {
        this.cuiVersion = cuiVersion;
    }

    /**
     * Detect date from a user's input.
     *
     * @param input the input to parse
     * @return a date
     */
    @Nullable
    public Calendar detectDate(String input) {
        checkNotNull(input);

        Time.setTimeZone(getTimeZone());
        Options opt = new com.sk89q.jchronic.Options();
        opt.setNow(Calendar.getInstance(getTimeZone()));
        Span date = Chronic.parse(input, opt);
        if (date == null) {
            return null;
        } else {
            return date.getBeginCalendar();
        }
    }

    /**
     * Construct a new edit session.
     *
     * @param player the player
     * @return an edit session
     */
    public EditSession createEditSession(Player player) {
        checkNotNull(player);

        // Create an edit session
        EditSession editSession = WorldEdit.getInstance()
            .getEditSessionFactory()
            .getEditSession(player.isPlayer() ? player.getWorld() : null, getBlockChangeLimit(), null, player);
        editSession.setFastMode(fastMode);
        Request.request()
            .setEditSession(editSession);
        Request.request()
            .setSession(this);
        Request.request()
            .setWorld(player.isPlayer() ? player.getWorld() : null);
        editSession.setMask(mask);

        return editSession;
    }

    /**
     * Checks if the session has fast mode enabled.
     *
     * @return true if fast mode is enabled
     */
    public boolean hasFastMode() {
        return fastMode;
    }

    /**
     * Set fast mode.
     *
     * @param fastMode true if fast mode is enabled
     */
    public void setFastMode(boolean fastMode) {
        this.fastMode = fastMode;
    }

    /**
     * Get the mask.
     *
     * @return mask, may be null
     */
    public Mask getMask() {
        return mask;
    }

    /**
     * Set a mask.
     *
     * @param mask mask or null
     */
    public void setMask(Mask mask) {
        this.mask = mask;
    }

}
