package com.sk89q.worldedit.blocks;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.sk89q.jnbt.CompoundTag;
import com.sk89q.jnbt.IntTag;
import com.sk89q.worldedit.Vector;
import com.sk89q.worldedit.WorldEdit;
import com.sk89q.worldedit.entity.Player;
import com.sk89q.worldedit.extension.input.NoMatchException;
import com.sk89q.worldedit.extension.input.ParserContext;
import com.sk89q.worldedit.extent.ChangeSetExtent;
import com.sk89q.worldedit.extent.Extent;
import com.sk89q.worldedit.extent.reorder.MultiStageReorder;
import com.sk89q.worldedit.function.mask.BlockMask;
import com.sk89q.worldedit.function.mask.FuzzyBlockMask;
import com.sk89q.worldedit.history.change.Change;
import com.sk89q.worldedit.history.changeset.ChangeSet;
import com.sk89q.worldedit.world.World;

public class TileEntityIdBlockTest {

    private static final int MACHINES = 2417;
    private static final int DYNAMO_UV = 38;
    private static final int DYNAMO_ZPM = 37;

    /** What both dynamos have as metadata. */
    private static final int WRENCH_LEVEL = 2;

    private final int originalMaxData = BaseBlock.MAX_DATA;

    private final Player player = mock(Player.class);
    private final World world = mock(World.class);

    private static CompoundTag nbt(int id) {
        return new CompoundTag(Collections.singletonMap("mID", new IntTag(id)));
    }

    private static BaseBlock placed(int id) {
        return new BaseBlock(MACHINES, WRENCH_LEVEL, nbt(id));
    }

    private static TileEntityIdBlock created(int id) {
        return new TileEntityIdBlock(MACHINES, WRENCH_LEVEL, nbt(id), "mID", id);
    }

    @Before
    public void setUp() {
        // GregTech requires EndlessIDs
        BaseBlock.MAX_DATA = 65535;
        when(world.isValidBlockType(anyInt())).thenReturn(true);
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
            public TileEntityIdBlock create(int blockId, int id, Player player) {
                return getName(id) != null ? new TileEntityIdBlock(blockId, WRENCH_LEVEL, nbt(id), "mID", id) : null;
            }

            @Override
            public String getName(int id) {
                return id == DYNAMO_UV || id == DYNAMO_ZPM ? "Dynamo Hatch" : null;
            }
        });
    }

    @After
    public void tearDown() {
        BlockType.setTileEntityIds(null);
        BaseBlock.MAX_DATA = originalMaxData;
    }

    private ParserContext context(boolean wildcard) {
        ParserContext context = new ParserContext();
        context.setActor(player);
        context.setWorld(world);
        context.setRestricted(false);
        context.setPreferringWildcard(wildcard);
        return context;
    }

    private BaseBlock parse(String input, boolean wildcard) throws Exception {
        return WorldEdit.getInstance()
            .getBlockFactory()
            .parseFromInput(input, context(wildcard));
    }

    private Set<BaseBlock> parseFilter(String input) throws Exception {
        return WorldEdit.getInstance()
            .getBlockFactory()
            .parseFromListInput(input, context(true));
    }

    private static void assertMatches(boolean expected, Set<BaseBlock> filter, BaseBlock block) {
        Extent extent = mock(Extent.class);
        when(extent.getBlock(any(Vector.class))).thenReturn(block);
        when(extent.getLazyBlock(any(Vector.class)))
            .thenReturn(new LazyBlock(block.getType(), block.getData(), extent, Vector.ZERO));
        assertEquals("BlockMask", expected, new BlockMask(extent, filter).test(Vector.ZERO));
        assertEquals("FuzzyBlockMask", expected, new FuzzyBlockMask(extent, filter).test(Vector.ZERO));
    }

    @Test
    public void theNumberAfterTheColonIsTheMachine() throws Exception {
        BaseBlock block = parse("2417:38", false);

        assertEquals(MACHINES, block.getType());
        assertEquals(WRENCH_LEVEL, block.getData());
        assertEquals(
            DYNAMO_UV,
            block.getNbtData()
                .getInt("mID"));
    }

    @Test
    public void unknownMachinesAreNotPlaced() throws Exception {
        for (String input : new String[] { "2417:99", "2417:0", "2417" }) {
            try {
                parse(input, false);
                fail(input);
            } catch (NoMatchException expected) {
                assertTrue(
                    expected.getMessage()
                        .contains("machine"));
            }
        }
    }

    @Test
    public void masksTellMachinesWithTheSameDataApart() throws Exception {
        assertMatches(true, parseFilter("2417:38"), placed(DYNAMO_UV));
        assertMatches(false, parseFilter("2417:38"), placed(DYNAMO_ZPM));
        assertMatches(false, parseFilter("2417:2"), placed(DYNAMO_UV));
        assertMatches(false, parseFilter("2417:38"), new BaseBlock(1, WRENCH_LEVEL));
    }

    @Test
    public void masksKeepEveryListedMachine() throws Exception {
        Set<BaseBlock> filter = parseFilter("2417:38,2417:37,1");

        assertEquals(3, filter.size());
        assertMatches(true, filter, placed(DYNAMO_UV));
        assertMatches(true, filter, placed(DYNAMO_ZPM));
        assertMatches(true, filter, new BaseBlock(1, 5));
        assertMatches(false, filter, placed(40));
    }

    @Test
    public void withoutAnIdAMaskMatchesEveryMachine() throws Exception {
        assertMatches(true, parseFilter("2417"), placed(DYNAMO_UV));
        assertMatches(true, parseFilter("2417"), new BaseBlock(MACHINES, 0));
    }

    @Test
    public void zeroFindsBlocksWithoutAMachine() throws Exception {
        assertMatches(true, parseFilter("2417:0"), new BaseBlock(MACHINES, 38, nbt(0)));
        assertMatches(true, parseFilter("2417:0"), new BaseBlock(MACHINES, 38));
        assertMatches(false, parseFilter("2417:0"), placed(DYNAMO_UV));
    }

    @Test
    public void machinesMatchWhateverTheirData() throws Exception {
        assertMatches(true, parseFilter("2417:38"), new BaseBlock(MACHINES, 1, nbt(DYNAMO_UV)));
    }

    @Test
    public void tileEntitiesAreOnlyReadWhenTheBlockMatches() throws Exception {
        Extent extent = mock(Extent.class);
        when(extent.getBlock(any(Vector.class))).thenReturn(placed(DYNAMO_UV));
        when(extent.getLazyBlock(any(Vector.class))).thenAnswer(i -> new LazyBlock(1, 0, extent, Vector.ZERO));
        FuzzyBlockMask mask = new FuzzyBlockMask(extent, parseFilter("2417:37,2417:38"));

        assertFalse(mask.test(Vector.ZERO));
        verify(extent, never()).getBlock(any(Vector.class));

        when(extent.getLazyBlock(any(Vector.class)))
            .thenAnswer(i -> new LazyBlock(MACHINES, WRENCH_LEVEL, extent, Vector.ZERO));
        assertTrue(mask.test(Vector.ZERO));
        verify(extent, times(1)).getBlock(any(Vector.class));
    }

    @Test
    public void theMachineInHandIsUsed() throws Exception {
        TileEntityIdBlock held = new TileEntityIdBlock(MACHINES, WRENCH_LEVEL, nbt(DYNAMO_UV), "mID", DYNAMO_UV);
        when(player.getBlockInHand()).thenReturn(held);

        assertSame(held, parse("hand", false));
        assertMatches(true, parseFilter("hand"), placed(DYNAMO_UV));
        assertMatches(false, parseFilter("hand"), placed(DYNAMO_ZPM));
    }

    @Test
    public void otherBlocksAreLeftAlone() throws Exception {
        BaseBlock chest = new BaseBlock(BlockID.CHEST, 2, nbt(DYNAMO_UV));

        assertSame(chest, TileEntityIdBlock.of(chest));
        assertEquals(BaseBlock.class, parse("3034:7", false).getClass());
        assertEquals(7, parse("3034:7", false).getData());
        assertNull(parse("3034:7", false).getNbtData());

        BlockType.setTileEntityIds(null);
        assertEquals(2, parse("2417:2", false).getData());
    }

    @Test
    public void setsKeepDifferentMachines() {
        BaseBlock uv = TileEntityIdBlock.of(placed(DYNAMO_UV));
        BaseBlock zpm = TileEntityIdBlock.of(placed(DYNAMO_ZPM));

        assertEquals(2, new HashSet<BaseBlock>(Arrays.asList(uv, zpm, TileEntityIdBlock.of(placed(DYNAMO_UV)))).size());
    }

    @Test
    public void replacingAMachineWithOneOfTheSameMetadataCounts() throws Exception {
        Extent extent = mock(Extent.class);
        when(extent.getLazyBlock(any(Vector.class))).thenReturn(placed(DYNAMO_UV));
        MultiStageReorder reorder = new MultiStageReorder(extent, true);

        assertTrue(reorder.setBlock(new Vector(0, 0, 0), created(DYNAMO_ZPM)));
        assertFalse(reorder.setBlock(new Vector(1, 0, 0), created(DYNAMO_UV)));
        // Writing the same machine would only empty it
        assertEquals(1, reorder.pendingBlockCount());
    }

    @Test
    public void theSameMachineIsLeftAsItIs() throws Exception {
        Extent world = mock(Extent.class);
        when(world.getBlock(any(Vector.class))).thenReturn(placed(DYNAMO_UV));
        when(world.setBlock(any(Vector.class), any(BaseBlock.class))).thenReturn(true);
        ChangeSet history = mock(ChangeSet.class);
        ChangeSetExtent extent = new ChangeSetExtent(world, history);

        assertFalse(extent.setBlock(Vector.ZERO, created(DYNAMO_UV)));
        verify(history, never()).add(any(Change.class));
        verify(world, never()).setBlock(any(Vector.class), any(BaseBlock.class));

        assertTrue(extent.setBlock(Vector.ZERO, created(DYNAMO_ZPM)));
        verify(history).add(any(Change.class));
    }

    @Test
    public void searchesFindMachinesWhatever() throws Exception {
        // What //count -d and //replacenear -f use: a block without a data value means data value 0
        ParserContext context = context(false);
        context.setSearching(true);
        BaseBlock any = WorldEdit.getInstance()
            .getBlockFactory()
            .parseFromInput("2417", context);
        BaseBlock lost = WorldEdit.getInstance()
            .getBlockFactory()
            .parseFromInput("2417:0", context);

        assertMatches(true, Collections.singleton(any), placed(DYNAMO_UV));
        assertMatches(true, Collections.singleton(lost), new BaseBlock(MACHINES, DYNAMO_UV));
        assertMatches(false, Collections.singleton(lost), placed(DYNAMO_UV));
        assertEquals(
            0,
            WorldEdit.getInstance()
                .getBlockFactory()
                .parseFromInput("35", context)
                .getData());
    }

    @Test
    public void equalityAgreesBothWays() {
        BaseBlock uv = TileEntityIdBlock.of(placed(DYNAMO_UV));
        BaseBlock zpm = TileEntityIdBlock.of(placed(DYNAMO_ZPM));
        BaseBlock plain = new BaseBlock(MACHINES, WRENCH_LEVEL);

        assertFalse(uv.equals(plain));
        assertFalse(plain.equals(uv));
        assertEquals(3, new HashSet<BaseBlock>(Arrays.asList(uv, plain, zpm)).size());
        assertEquals(3, new HashSet<BaseBlock>(Arrays.asList(plain, uv, zpm)).size());
    }

    @Test
    public void blocksThatLostTheirMachineAreCountedTogether() {
        // //set 2417:38 used to place data value 38 without a machine
        BaseBlock a = TileEntityIdBlock.of(new BaseBlock(MACHINES, DYNAMO_UV));
        BaseBlock b = TileEntityIdBlock.of(new BaseBlock(MACHINES, DYNAMO_ZPM));

        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
    }

    @Test
    public void machinesAddedToAMaskLaterAreToldApart() {
        Extent extent = mock(Extent.class);
        when(extent.getBlock(any(Vector.class))).thenReturn(placed(DYNAMO_ZPM));
        BlockMask mask = new BlockMask(extent);

        mask.getBlocks()
            .add(created(DYNAMO_UV));
        assertFalse(mask.test(Vector.ZERO));
        mask.getBlocks()
            .add(created(DYNAMO_ZPM));
        assertTrue(mask.test(Vector.ZERO));
    }
}
