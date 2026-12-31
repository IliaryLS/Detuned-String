package detunedstring.world.blocks.entangle;

import arc.Core;
import arc.math.Mathf;
import arc.struct.ObjectIntMap;
import arc.util.io.Reads;
import arc.util.io.Writes;
import detunedstring.DetunedStringMod;
import detunedstring.graphics.EntangleFx;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.gen.Building;
import mindustry.logic.LAccess;
import mindustry.logic.LVar;
import mindustry.type.Item;
import mindustry.world.Block;
import mindustry.world.blocks.logic.MemoryBlock;
import mindustry.world.blocks.logic.MessageBlock;
import mindustry.world.blocks.production.GenericCrafter;

/**
 * Native Java implementation of the Operator Synthesizer (entangle-operator-wp.mlog v1.3).
 * - Track A: disables adjacent same-team processors and converts ln(1 + rawCompute) * 40 / 120 * timeScale
 *   into Entangle Operators while supplied with Phase Fabric.
 * - Track B: drives the 61-slot Mini-Blockchain PoW challenge on adjacent same-team MemoryCells (+8 ops per valid nonce).
 * - Message boards: populates localized guide text every 40 scans (2s).
 */
public class OperatorSynthesizerBlock extends GenericCrafter {
    public static final float LOG_SCALE = 40f;
    public static final float RATE_DIV = 120f;
    public static final int BLOCK_REWARD = 8;
    public static final float CYCLE_TICKS = 3f; // 0.05s = 20 Hz

    // Deterministic 12-tile perimeter around a 3x3 building centered at (sx, sy)
    // Order matches WP v1.3: N/top (3), E/right (3), S/bottom (3), W/left (3)
    private static final int[] PERIM_DX = {-1, 0, 1, 2, 2, 2, 1, 0, -1, -2, -2, -2};
    private static final int[] PERIM_DY = {2, 2, 2, 1, 0, -1, -2, -2, -2, -1, 0, 1};

    // Cardinal side tie-breaker order (S, W, N, E) matching WP cell_owner check
    private static final int[] DIR_DX = {0, -1, 0, 1};
    private static final int[] DIR_DY = {-1, 0, 1, 0};

    private static final ObjectIntMap<Block> processorWeights = new ObjectIntMap<>();
    private static boolean weightsResolved = false;

    public static void registerProcessorWeight(Block block, int weight) {
        if (block != null && weight > 0) {
            processorWeights.put(block, weight);
        }
    }

    private static void ensureProcessorWeights() {
        if (weightsResolved) return;
        weightsResolved = true;
        registerProcessorWeight(Blocks.microProcessor, 2);
        registerProcessorWeight(Blocks.logicProcessor, 8);
        registerProcessorWeight(Blocks.hyperProcessor, 25);
        if (Vars.content != null) {
            registerProcessorWeight(Vars.content.block(DetunedStringMod.name("quantum-processor")), 60);
        }
    }

    public OperatorSynthesizerBlock(String name) {
        super(name);
        update = true;
        hasItems = true;
    }

    public class OperatorSynthesizerBuild extends GenericCrafterBuild {
        public float scanTimer = 0f;
        public float passiveAccum = 0f;
        public int powSeed = 0;
        public int powExpected = 0;
        public boolean powInitialized = false;
        private int msgCounter = 0;

        private final LVar tmpAddr = new LVar("addr");
        private final LVar tmpVal = new LVar("val");

        @Override
        public void updateTile() {
            super.updateTile();
            if (Vars.net.client()) return;

            scanTimer += delta();
            if (scanTimer < CYCLE_TICKS) return;
            scanTimer -= CYCLE_TICKS;

            runCycle();
        }

        /**
         * Exposed for deterministic headless testing as well as normal updateTile() ticking.
         */
        public void runCycle() {
            if (Vars.net.client()) return;
            Item opItem = EntangleNetwork.getOperatorItem();
            if (opItem == null) return;

            int sx = tileX();
            int sy = tileY();
            ensureProcessorWeights();

            int rawCompute = 0;
            Building prevAdj = null;
            boolean powDone = false;
            boolean updateMsg = (msgCounter % 40 == 0);
            msgCounter++;

            for (int pi = 0; pi < 12; pi++) {
                Building adj = Vars.world.build(sx + PERIM_DX[pi], sy + PERIM_DY[pi]);
                if (adj == null) {
                    prevAdj = null;
                    continue;
                }
                if (adj == prevAdj) {
                    continue;
                }
                prevAdj = adj;
                if (adj.team != team) continue;

                if (adj instanceof MessageBlock.MessageBuild msgBuild) {
                    if (updateMsg && msgBuild.message != null) {
                        String guide = Core.bundle.get("dp.entangle.guide", "");
                        if (!guide.isEmpty() && msgBuild.message.length() == 0) {
                            msgBuild.message.append(guide);
                        }
                    }
                    continue;
                }

                if (adj instanceof MemoryBlock.MemoryBuild cell) {
                    if (!powDone && ownsMemoryCell(cell, pi)) {
                        powDone = processMemoryCell(cell, opItem);
                    }
                    continue;
                }

                int weight = processorWeights.get(adj.block, 0);
                if (weight > 0) {
                    adj.control(LAccess.enabled, 0, 0, 0, 0);
                    rawCompute += weight;
                }
            }

            // Track A: Logarithmic passive compute generation (requires enabled, efficiency > 0, Phase Fabric > 0)
            if (enabled && efficiency > 0f && items.get(Items.phaseFabric) > 0 && rawCompute > 0) {
                int curOps = items.get(opItem);
                if (curOps < block.itemCapacity) {
                    float effCompute = Mathf.floor((float)(Math.log(rawCompute + 1.0) * LOG_SCALE * timeScale()));
                    if (effCompute > 0f) {
                        passiveAccum += effCompute / RATE_DIV;
                        int grant = (int) passiveAccum;
                        if (grant > 0) {
                            passiveAccum -= grant;
                            int actual = Math.min(grant, block.itemCapacity - curOps);
                            if (actual > 0) {
                                EntangleNetwork.setItemSynced(this, opItem, curOps + actual);
                            }
                        }
                    }
                }
            }
        }

        private boolean ownsMemoryCell(MemoryBlock.MemoryBuild cell, int pi) {
            int side = pi / 3;
            int tx = cell.tileX();
            int ty = cell.tileY();
            for (int dir = 0; dir < side; dir++) {
                Building neighbor = Vars.world.build(tx - DIR_DX[dir], ty - DIR_DY[dir]);
                if (neighbor != null && neighbor.team == team && neighbor.block == block && neighbor != this) {
                    return false;
                }
            }
            return true;
        }

        private boolean processMemoryCell(MemoryBlock.MemoryBuild cell, Item opItem) {
            if (!enabled || efficiency <= 0f || items.get(Items.phaseFabric) <= 0) return false;
            int curOps = items.get(opItem);
            if (curOps >= block.itemCapacity) return false;

            double initFlag = readCell(cell, 63);
            if (!powInitialized || initFlag != 36.0) {
                initTable(cell);
                issueChallenge(cell);
                return true;
            }

            double target = readCell(cell, 0);
            double shownSeed = readCell(cell, 1);
            if (target != powExpected || shownSeed != powSeed) {
                restoreChallenge(cell);
                return true;
            }

            double submitted = readCell(cell, 2);
            if (submitted == 0.0) {
                return false;
            }

            if (submitted < 1.0 || submitted != Math.floor(submitted)) {
                restoreChallenge(cell);
                return true;
            }

            long k = ((long) submitted) % 61L;
            long ht = (k + powSeed) * k;
            long hv = ((ht * 37L + 11L) % 61L) + 1L;
            if (hv != powExpected) {
                restoreChallenge(cell);
                return true;
            }

            int actual = Math.min(BLOCK_REWARD, block.itemCapacity - curOps);
            if (actual > 0) {
                EntangleNetwork.setItemSynced(this, opItem, curOps + actual);
                EntangleFx.playEffect(EntangleFx.powReward, x, y);
            }
            issueChallenge(cell);
            return true;
        }

        private void initTable(MemoryBlock.MemoryBuild cell) {
            for (int i = 0; i < 61; i++) {
                int val = ((i * 37 + 11) % 61) + 1;
                writeCell(cell, 3 + i, val);
            }
            powInitialized = true;
        }

        private void issueChallenge(MemoryBlock.MemoryBuild cell) {
            powSeed = (powSeed % 60) + 1;
            int salt = Mathf.random(1, 60);
            int ht = (salt + powSeed) * salt;
            powExpected = ((ht * 37 + 11) % 61) + 1;
            restoreChallenge(cell);
        }

        private void restoreChallenge(MemoryBlock.MemoryBuild cell) {
            writeCell(cell, 0, powExpected);
            writeCell(cell, 1, powSeed);
            writeCell(cell, 2, 0);
        }

        private double readCell(MemoryBlock.MemoryBuild cell, int addr) {
            tmpAddr.setnum(addr);
            tmpVal.setnum(0);
            cell.read(tmpAddr, tmpVal);
            return tmpVal.num();
        }

        private void writeCell(MemoryBlock.MemoryBuild cell, int addr, double val) {
            tmpAddr.setnum(addr);
            tmpVal.setnum(val);
            cell.write(tmpAddr, tmpVal);
        }

        @Override
        public byte version() {
            return 1;
        }

        @Override
        public void write(Writes write) {
            super.write(write);
            write.i(powSeed);
            write.i(powExpected);
            write.bool(powInitialized);
            write.f(passiveAccum);
        }

        @Override
        public void read(Reads read, byte revision) {
            super.read(read, revision);
            if (revision >= 1) {
                powSeed = read.i();
                powExpected = read.i();
                powInitialized = read.bool();
                passiveAccum = read.f();
            } else {
                powSeed = 0;
                powExpected = 0;
                powInitialized = false;
                passiveAccum = 0f;
            }
        }
    }
}
