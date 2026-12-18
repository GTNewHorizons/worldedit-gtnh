package com.sk89q.worldedit.blocks;

import static com.google.common.base.Preconditions.checkNotNull;

import javax.annotation.Nullable;

import com.sk89q.jnbt.CompoundTag;

/**
 * A block told apart by an ID in its tile entity, see {@link TileEntityIds}. As something to search for,
 * it matches the blocks with the same ID whatever their data value is.
 */
public class TileEntityIdBlock extends BaseBlock {

    private final String key;
    private final int tileEntityId;

    /**
     * Create a new instance.
     *
     * @param id           the block ID
     * @param data         the block's real data value
     * @param nbtData      the tile entity's data, or null if the block is only something to search for
     * @param key          the name of the tag holding the ID
     * @param tileEntityId the ID
     */
    public TileEntityIdBlock(int id, int data, @Nullable CompoundTag nbtData, String key, int tileEntityId) {
        super(id, data, nbtData);
        this.key = checkNotNull(key);
        this.tileEntityId = tileEntityId;
    }

    /**
     * Read the ID in a block's tile entity, for the blocks that have one.
     *
     * @param block the block; its tile entity data is only read for IDs where it matters
     * @return the block with its ID, which is 0 if the tile entity is missing, or the same block if it
     *         isn't {@linkplain TileEntityIds#covers covered}
     */
    public static BaseBlock of(BaseBlock block) {
        TileEntityIds ids = BlockType.getTileEntityIds();
        if (block instanceof TileEntityIdBlock || ids == null
            || block.hasWildcardData()
            || !ids.covers(block.getId())) {
            return block;
        }
        CompoundTag nbt = block.getNbtData();
        return new TileEntityIdBlock(
            block.getId(),
            block.getData(),
            nbt,
            ids.getKey(),
            nbt != null ? nbt.asInt(ids.getKey()) : 0);
    }

    /**
     * Whether writing a block would only replace a machine with an empty copy of itself.
     *
     * @param block    the block to write
     * @param existing the block that is there
     * @return true if the block was {@linkplain TileEntityIds#create made} for the machine that is there
     */
    public static boolean isSameMachine(BaseBlock block, BaseBlock existing) {
        return block instanceof TileEntityIdBlock && block.getType() == existing.getType()
            && block.getData() == existing.getData()
            && block.equalsFuzzy(existing);
    }

    /**
     * Get the ID in the tile entity.
     *
     * @return the ID, or 0 if it has none
     */
    public int getTileEntityId() {
        return tileEntityId;
    }

    @Override
    public boolean equalsFuzzy(BaseBlock o) {
        if (getType() != o.getType()) {
            return false;
        }
        if (o.hasWildcardData()) {
            return true;
        }
        if (o instanceof TileEntityIdBlock) {
            return tileEntityId == ((TileEntityIdBlock) o).tileEntityId;
        }
        CompoundTag nbt = o.getNbtData();
        return tileEntityId == (nbt != null ? nbt.asInt(key) : 0);
    }

    // Different machines often have the same data value, and a set must keep both. The data value comes
    // with the machine, so it is left out, which also puts together the blocks that lost theirs.
    @Override
    public boolean equals(Object o) {
        if (!(o instanceof TileEntityIdBlock)) {
            return false;
        }
        TileEntityIdBlock other = (TileEntityIdBlock) o;
        return getType() == other.getType() && tileEntityId == other.tileEntityId;
    }

    @Override
    public int hashCode() {
        return 31 * getType() + tileEntityId;
    }

    @Override
    public String toString() {
        return "Block{ID:" + getId() + ", Data: " + getData() + ", Tile entity ID: " + tileEntityId + "}";
    }
}
