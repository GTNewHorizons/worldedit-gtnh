package com.sk89q.worldedit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.mockito.invocation.InvocationOnMock;
import org.mockito.stubbing.Answer;

import com.sk89q.jnbt.CompoundTag;
import com.sk89q.jnbt.IntTag;
import com.sk89q.jnbt.Tag;
import com.sk89q.worldedit.blocks.BaseBlock;
import com.sk89q.worldedit.blocks.BlockID;
import com.sk89q.worldedit.blocks.BlockType;
import com.sk89q.worldedit.blocks.TileEntityIdBlock;
import com.sk89q.worldedit.blocks.TileEntityIds;
import com.sk89q.worldedit.entity.Player;
import com.sk89q.worldedit.event.extent.EditSessionEvent;
import com.sk89q.worldedit.regions.CuboidRegion;
import com.sk89q.worldedit.util.eventbus.EventBus;
import com.sk89q.worldedit.world.World;

/**
 * Runs edits with GregTech machine IDs through a real {@link EditSession}, including its reorder queue,
 * against an in-memory world.
 */
public class MachineIdEditTest {

    private static final int MACHINES = 2417;
    private static final int DYNAMO_UV = 38;
    private static final int WRENCH_LEVEL = 2;
    private static final Vector AT = new Vector(1, 10, 1);

    private final int originalMaxData = BaseBlock.MAX_DATA;
    private final Map<String, BaseBlock> blocks = new HashMap<String, BaseBlock>();
    private World world;

    private static String key(Vector position) {
        return position.getBlockX() + "," + position.getBlockY() + "," + position.getBlockZ();
    }

    private BaseBlock get(Vector position) {
        BaseBlock block = blocks.get(key(position));
        return block != null ? block : new BaseBlock(BlockID.AIR);
    }

    /** A machine as the world gives it, holding some energy. */
    private static BaseBlock filled(int data, int energy) {
        Map<String, Tag> tags = new HashMap<String, Tag>();
        tags.put("mID", new IntTag(DYNAMO_UV));
        tags.put("energy", new IntTag(energy));
        return new BaseBlock(MACHINES, data, new CompoundTag(tags));
    }

    /** A machine made from its ID, as typing 2417:38 gives. */
    private static TileEntityIdBlock created() {
        CompoundTag tag = new CompoundTag(Collections.<String, Tag>singletonMap("mID", new IntTag(DYNAMO_UV)));
        return new TileEntityIdBlock(MACHINES, WRENCH_LEVEL, tag, "mID", DYNAMO_UV);
    }

    private static boolean isEmpty(BaseBlock block) {
        return block.getType() == MACHINES && !block.getNbtData()
            .containsKey("energy");
    }

    private static int energy(BaseBlock block) {
        return block.getNbtData()
            .asInt("energy");
    }

    @Before
    public void setUp() throws Exception {
        BaseBlock.MAX_DATA = 65535;
        BlockType.setTileEntityIds(new TileEntityIds() {

            @Override
            public boolean covers(int blockId) {
                return blockId == MACHINES;
            }

            @Override
            public String getKey() {
                return "mID";
            }

            @Override
            public TileEntityIdBlock create(int blockId, int tileEntityId, Player player) {
                return created();
            }

            @Override
            public String getName(int tileEntityId) {
                return "UV Dynamo Hatch";
            }
        });

        world = mock(World.class, withSettings().stubOnly());
        when(world.isValidBlockType(anyInt())).thenReturn(true);
        when(world.getMaxY()).thenReturn(255);
        Answer<BaseBlock> read = new Answer<BaseBlock>() {

            @Override
            public BaseBlock answer(InvocationOnMock call) {
                return get(call.<Vector>getArgument(0));
            }
        };
        when(world.getBlock(any(Vector.class))).thenAnswer(read);
        when(world.getLazyBlock(any(Vector.class))).thenAnswer(read);
        Answer<Boolean> write = new Answer<Boolean>() {

            @Override
            public Boolean answer(InvocationOnMock call) {
                blocks.put(key(call.<Vector>getArgument(0)), call.<BaseBlock>getArgument(1));
                return true;
            }
        };
        when(world.setBlock(any(Vector.class), any(BaseBlock.class))).thenAnswer(write);
        when(world.setBlock(any(Vector.class), any(BaseBlock.class), anyBoolean())).thenAnswer(write);
    }

    @After
    public void tearDown() {
        BlockType.setTileEntityIds(null);
        BaseBlock.MAX_DATA = originalMaxData;
    }

    private EditSession newSession() {
        EditSession session = new EditSession(
            new EventBus(),
            world,
            -1,
            null,
            new EditSessionEvent(world, null, -1, null));
        session.enableQueue();
        return session;
    }

    @Test
    public void theSameMachineIsReplacedAndCounted() throws Exception {
        blocks.put(key(AT), filled(WRENCH_LEVEL, 100));

        EditSession edit = newSession();
        assertTrue(edit.setBlock(AT, created()));
        edit.flushQueue();

        assertTrue(isEmpty(get(AT)));
    }

    @Test
    public void aMachineWithAnotherDataValueIsReplacedToo() throws Exception {
        blocks.put(key(AT), filled(5, 100));

        EditSession edit = newSession();
        assertTrue(edit.setBlock(AT, created()));
        edit.flushQueue();

        assertTrue(isEmpty(get(AT)));
        assertEquals(WRENCH_LEVEL, get(AT).getData());
    }

    @Test
    public void theLastQueuedWriteWins() throws Exception {
        // Mixed patterns write the center of //cyl several times
        blocks.put(key(AT), filled(WRENCH_LEVEL, 100));

        EditSession edit = newSession();
        edit.setBlock(AT, new BaseBlock(BlockID.AIR));
        edit.setBlock(AT, created());
        edit.flushQueue();

        assertTrue(isEmpty(get(AT)));
    }

    @Test
    public void aMachineAtPositionOneIsCopiedWithItsContents() throws Exception {
        blocks.put(key(AT), filled(WRENCH_LEVEL, 25));

        EditSession edit = newSession();
        edit.setBlock(AT, TileEntityIdBlock.of(filled(WRENCH_LEVEL, 100)));
        edit.flushQueue();

        assertEquals(100, energy(get(AT)));
    }

    @Test
    public void movingLeavesAnEmptyMachineBehind() throws Exception {
        blocks.put(key(AT), filled(WRENCH_LEVEL, 100));

        EditSession edit = newSession();
        edit.moveRegion(new CuboidRegion(AT, AT), new Vector(1, 0, 0), 2, true, created());
        edit.flushQueue();

        assertTrue(isEmpty(get(AT)));
        assertEquals(100, energy(get(AT.add(2, 0, 0))));
    }
}
