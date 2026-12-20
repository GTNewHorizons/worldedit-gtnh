package com.sk89q.worldedit.blocks;

import javax.annotation.Nullable;

import com.sk89q.worldedit.entity.Player;

/**
 * Knows the blocks that many different things share, told apart by an ID in their tile entity. Every
 * GregTech machine is the same block, and the number players know it by is not its metadata.
 *
 * <p>
 * For these blocks, the number after the colon in {@code 2417:38} is that ID.
 * </p>
 */
public interface TileEntityIds {

    /**
     * Whether a block is told apart by an ID in its tile entity.
     *
     * @param blockId the block ID
     * @return true if it is
     */
    boolean covers(int blockId);

    /**
     * The name of the tag holding the ID in the tile entity's data.
     *
     * @return the name
     */
    String getKey();

    /**
     * Create the block for an ID, ready to be placed.
     *
     * @param blockId      the block ID, which must be {@linkplain #covers covered}
     * @param tileEntityId the ID in the tile entity
     * @param player       the player placing it, who will own and face it, or null if there is none
     * @return the block, or null if nothing has that ID
     */
    @Nullable
    TileEntityIdBlock create(int blockId, int tileEntityId, @Nullable Player player);

    /**
     * Get the name of what has an ID.
     *
     * @param tileEntityId the ID in the tile entity
     * @return the name, or null if nothing has that ID
     */
    @Nullable
    String getName(int tileEntityId);
}
