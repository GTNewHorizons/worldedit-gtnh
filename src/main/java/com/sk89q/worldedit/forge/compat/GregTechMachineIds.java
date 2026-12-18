package com.sk89q.worldedit.forge.compat;

import javax.annotation.Nullable;

import net.minecraft.block.Block;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.server.MinecraftServer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.world.World;
import net.minecraftforge.common.util.ForgeDirection;

import com.sk89q.worldedit.blocks.TileEntityIdBlock;
import com.sk89q.worldedit.blocks.TileEntityIds;
import com.sk89q.worldedit.entity.Player;
import com.sk89q.worldedit.forge.NBTConverter;

import gregtech.GTMod;
import gregtech.api.GregTechAPI;
import gregtech.api.interfaces.metatileentity.IMetaTileEntity;
import gregtech.api.interfaces.tileentity.IGregTechTileEntity;
import gregtech.api.metatileentity.BaseTileEntity;
import gregtech.api.metatileentity.MetaPipeEntity;
import gregtech.api.metatileentity.implementations.MTEBasicMachine;
import gregtech.api.util.GTClientPreference;

/**
 * GregTech's machines, pipes and cables. They are all one block, its metadata only says which tool breaks
 * it, and the machine ID shown by tooltips and used by {@code /give} is in the tile entity.
 */
public class GregTechMachineIds implements TileEntityIds {

    @Override
    public boolean covers(int blockId) {
        // Not remembered, because each world can have its own block IDs
        return blockId > 0 && blockId == Block.getIdFromBlock(GregTechAPI.sBlockMachines);
    }

    @Override
    public String getKey() {
        return "mID";
    }

    @Nullable
    private static IMetaTileEntity find(int id) {
        return id > 0 && id < GregTechAPI.METATILEENTITIES.length ? GregTechAPI.METATILEENTITIES[id] : null;
    }

    @Nullable
    @Override
    public String getName(int id) {
        IMetaTileEntity machine = find(id);
        return machine != null ? machine.getLocalName() : null;
    }

    /**
     * Does what placing the machine by hand does (ItemMachines.placeBlockAt), on a tile entity that never
     * enters the world.
     */
    @Nullable
    @Override
    public TileEntityIdBlock create(int blockId, int id, @Nullable Player player) {
        IMetaTileEntity type = find(id);
        if (type == null) {
            return null;
        }

        int data = type.getTileEntityBaseType();
        EntityPlayerMP placer = player != null ? findEntity(player) : null;
        World world = placer != null ? placer.worldObj
            : MinecraftServer.getServer()
                .getEntityWorld();

        TileEntity tile = GregTechAPI.createTileEntity(data);
        tile.setWorldObj(world);
        IGregTechTileEntity base = (IGregTechTileEntity) tile;
        base.setInitialValuesAsNBT(null, (short) id);
        IMetaTileEntity machine = base.getMetaTileEntity();
        boolean basicMachine = machine instanceof MTEBasicMachine;

        if (placer != null) {
            base.setOwnerName(placer.getDisplayName());
            base.setOwnerUuid(placer.getUniqueID());

            // Reads the owner's preferences, so it needs one. A pipe's only updates its connections.
            if (basicMachine) {
                // What it does besides turning the machine, which can't be done yet and is done below
                GTClientPreference preference = GTMod.proxy.getClientPreference(placer.getUniqueID());
                if (preference != null) {
                    MTEBasicMachine basic = (MTEBasicMachine) machine;
                    basic.mDisableFilter = !preference.isSingleBlockInitialFilterEnabled();
                    basic.mDisableMultiStack = !preference.isSingleBlockInitialMultiStackEnabled();
                }
            } else if (!(machine instanceof MetaPipeEntity)) {
                machine.initDefaultModes(null);
            }
        }
        ForgeDirection facing = BaseTileEntity
            .getSideForPlayerPlacing(placer, ForgeDirection.UP, base.getValidFacings());

        NBTTagCompound tag = new NBTTagCompound();
        tile.writeToNBT(tag);
        // Written instead of calling setFrontFacing, which would add the machine to IC2's energy net
        if (tag.hasKey("mFacing") && base.isValidFacing(facing)) {
            if (basicMachine) {
                // The main side looks at the player and the output side away, as MTEBasicMachine.setMainFacing
                if (facing.offsetY != 0) {
                    facing = ForgeDirection.WEST;
                }
                tag.setInteger("mMainFacing", facing.ordinal());
                facing = facing.getOpposite();
            }
            tag.setShort("mFacing", (short) facing.ordinal());
        }

        return new TileEntityIdBlock(blockId, data, NBTConverter.fromNative(tag), getKey(), id);
    }

    @Nullable
    private static EntityPlayerMP findEntity(Player player) {
        for (Object online : MinecraftServer.getServer()
            .getConfigurationManager().playerEntityList) {
            EntityPlayerMP entity = (EntityPlayerMP) online;
            if (entity.getUniqueID()
                .equals(player.getUniqueId())) {
                return entity;
            }
        }
        return null;
    }
}
