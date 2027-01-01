package detunedstring.world.blocks.entangle;

import arc.Core;
import arc.graphics.Blending;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Fill;
import arc.graphics.g2d.Lines;
import arc.math.Mathf;
import arc.scene.ui.layout.Table;
import arc.struct.ObjectIntMap;
import arc.util.Scaling;
import arc.util.Time;
import arc.util.io.Reads;
import arc.util.io.Writes;
import detunedstring.DetunedStringMod;
import detunedstring.graphics.EntangleFx;
import detunedstring.world.meta.DetunedStats;
import mindustry.Vars;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.gen.Building;
import mindustry.graphics.Drawf;
import mindustry.graphics.Layer;
import mindustry.logic.LAccess;
import mindustry.logic.LExecutor;
import mindustry.logic.LReadable;
import mindustry.logic.LVar;
import mindustry.logic.LWritable;
import mindustry.type.Item;
import mindustry.ui.Styles;
import mindustry.world.Block;
import mindustry.world.blocks.logic.MemoryBlock;
import mindustry.world.blocks.production.GenericCrafter;
import mindustry.world.meta.Stat;

import java.util.Locale;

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

    @Override
    public void setStats() {
        super.setStats();
        Item opItem = EntangleNetwork.getOperatorItem();
        if (opItem == null) return;

        stats.add(Stat.output, table -> {
            table.table(header -> {
                header.image(opItem.uiIcon).size(Vars.iconMed).padRight(5f);
                header.add(opItem.localizedName);
                header.add(Core.bundle.get("stat.detuned-string-operator-single")).color(Color.lightGray).right().expandX().padLeft(10f);
            }).growX().row();
            table.table(this::displayProcessors).growX().colspan(table.getColumns()).row();
        });
        stats.add(DetunedStats.powChallenge, table -> {
            table.add(Core.bundle.format("stat.detuned-string-operator-pow-reward", BLOCK_REWARD)).left().expandX().row();
            table.table(Styles.grayPanel, info -> {
                info.margin(10f).left().defaults().left();
                info.add("[accent]slot[[3 + ((k + seed) × k) % 61] == target[]").row();
                info.add(Core.bundle.get("stat.detuned-string-pow-ports")).color(Color.lightGray).padTop(5f);
            }).growX().colspan(table.getColumns()).pad(5f).row();
        });
    }

    private void displayProcessors(Table list) {
        ensureProcessorWeights();
        var processors = Vars.content.blocks().select(processorWeights::containsKey);
        processors.sort(b -> processorWeights.get(b, 0));
        for (Block processor : processors) {
            int weight = processorWeights.get(processor, 0);
            int ips = Math.round(weight * Time.toSeconds);
            float rate = effectiveCompute(weight, 1f) * Time.toSeconds / (RATE_DIV * CYCLE_TICKS);
            list.table(Styles.grayPanel, row -> {
                row.image(processor.uiIcon).size(40f).scaling(Scaling.fit).pad(10f);
                row.table(info -> {
                    info.add(processor.localizedName).left().row();
                    info.add(ips + " IPS").color(Color.lightGray).left();
                }).left();
                row.add(Core.bundle.format("stat.detuned-string-operator-rate", String.format(Locale.ROOT, "%.2f", rate)))
                    .expandX().right().pad(10f).padRight(15f);
            }).growX().pad(5f).row();
        }
        list.add(Core.bundle.get("stat.detuned-string-operator-total")).left().color(Color.lightGray).padLeft(5f).padTop(3f).row();
        list.add(Core.bundle.get("stat.detuned-string-operator-formula")).left().color(Color.lightGray)
            .fontScale(0.85f).padLeft(5f).padTop(3f).padBottom(6f);
    }

    // The original world processor sums per-tick weights before rounding once per scan.
    private static int effectiveCompute(int rawCompute, float speed) {
        return (int)Math.floor(Math.log(rawCompute + 1.0) * LOG_SCALE * speed);
    }

    public class OperatorSynthesizerBuild extends GenericCrafterBuild implements LReadable, LWritable {
        public float scanTimer = 0f;
        public float passiveAccum = 0f;
        public int powSeed = 0;
        public int powExpected = 0;
        public boolean powInitialized = false;
        public int lastRawCompute = 0;
        public float visualWarmup = 0f;
        public float powFlash = 0f;

        private final LVar tmpAddr = new LVar("addr");
        private final LVar tmpVal = new LVar("val");

        @Override
        public void updateTile() {
            super.updateTile();
            float targetWarm = (enabled && efficiency > 0f && items.get(Items.phaseFabric) > 0) ? 1f : 0f;
            visualWarmup = Mathf.approachDelta(visualWarmup, targetWarm, 0.045f);
            powFlash = Mathf.approachDelta(powFlash, 0f, 0.032f);

            if (Vars.net.client()) return;

            Item opItem = EntangleNetwork.getOperatorItem();
            if (opItem != null && timer(timerDump, dumpTime / Math.max(0.01f, timeScale()))) {
                dump(opItem);
            }

            // entangle-operator-wp runs at 20 Hz. Only the passive grant scales with overdrive.
            scanTimer += Time.delta;
            while (scanTimer >= CYCLE_TICKS) {
                scanTimer -= CYCLE_TICKS;
                runCycle();
            }
        }

        @Override
        public boolean acceptItem(Building source, Item item) {
            return item == Items.phaseFabric && items.get(item) < getMaximumAccepted(item);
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

            lastRawCompute = rawCompute;

            // Track A: Logarithmic passive compute generation (requires enabled, efficiency > 0, Phase Fabric > 0)
            if (enabled && efficiency > 0f && items.get(Items.phaseFabric) > 0) {
                ensureDirectPowInitialized();
            }

            if (enabled && efficiency > 0f && items.get(Items.phaseFabric) > 0 && rawCompute > 0) {
                int curOps = items.get(opItem);
                if (curOps < block.itemCapacity) {
                    int effCompute = effectiveCompute(rawCompute, timeScale());
                    if (effCompute > 0f) {
                        passiveAccum += effCompute / RATE_DIV;
                        int grant = (int) passiveAccum;
                        if (grant > 0) {
                            passiveAccum -= grant;
                            int actual = Math.min(grant, block.itemCapacity - curOps);
                            if (actual > 0) {
                                EntangleNetwork.setItemSynced(this, opItem, curOps + actual);
                                EntangleFx.playEffect(EntangleFx.synthPulse, x, y);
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
                powFlash = 1f;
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

        private void ensureDirectPowInitialized() {
            if (!powInitialized) {
                powSeed = (powSeed % 60) + 1;
                int salt = Mathf.random(1, 60);
                int ht = (salt + powSeed) * salt;
                powExpected = ((ht * 37 + 11) % 61) + 1;
                powInitialized = true;
            }
        }

        private void rollNextChallenge() {
            powSeed = (powSeed % 60) + 1;
            int salt = Mathf.random(1, 60);
            int ht = (salt + powSeed) * salt;
            powExpected = ((ht * 37 + 11) % 61) + 1;
            powInitialized = true;
        }

        @Override
        public boolean readable(LExecutor exec) {
            return isValid() && (exec.team == team || exec.privileged);
        }

        @Override
        public void read(LVar position, LVar output) {
            ensureDirectPowInitialized();
            int addr = position.numi();
            if (addr == 0) {
                output.setnum(powExpected);
            } else if (addr == 1) {
                output.setnum(powSeed);
            } else if (addr == 2) {
                output.setnum(0);
            } else if (addr >= 3 && addr <= 63) {
                int idx = addr - 3;
                output.setnum(((idx * 37 + 11) % 61) + 1);
            } else {
                output.setnum(0);
            }
        }

        @Override
        public boolean writable(LExecutor exec) {
            return isValid() && (exec.team == team || exec.privileged);
        }

        @Override
        public void write(LVar position, LVar value) {
            if (Vars.net.client()) return;
            if (position.numi() != 2) return;
            if (!enabled || efficiency <= 0f || items.get(Items.phaseFabric) <= 0) return;

            Item opItem = EntangleNetwork.getOperatorItem();
            if (opItem == null) return;
            int curOps = items.get(opItem);
            if (curOps >= block.itemCapacity) return;

            ensureDirectPowInitialized();
            double submitted = value.num();
            if (submitted < 1.0 || submitted != Math.floor(submitted)) return;

            long k = ((long) submitted) % 61L;
            long ht = (k + powSeed) * k;
            long hv = ((ht * 37L + 11L) % 61L) + 1L;
            if (hv != powExpected) return;

            int actual = Math.min(BLOCK_REWARD, block.itemCapacity - curOps);
            if (actual > 0) {
                EntangleNetwork.setItemSynced(this, opItem, curOps + actual);
                powFlash = 1f;
                EntangleFx.playEffect(EntangleFx.powReward, x, y);
            }
            rollNextChallenge();
        }

        private void issueChallenge(MemoryBlock.MemoryBuild cell) {
            rollNextChallenge();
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
        public void draw() {
            super.draw();
            if (Vars.headless) return;
            ensureProcessorWeights();

            int sx = tileX();
            int sy = tileY();
            int liveCompute = 0;
            Building prevAdj = null;
            float tetherBase = 0.25f + 0.75f * visualWarmup;

            // Draw live energy tethers from adjacent processors & MemoryCells
            for (int pi = 0; pi < 12; pi++) {
                Building adj = Vars.world.build(sx + PERIM_DX[pi], sy + PERIM_DY[pi]);
                if (adj == null || adj == prevAdj) {
                    prevAdj = adj;
                    continue;
                }
                prevAdj = adj;
                if (adj.team != team) continue;

                if (adj instanceof MemoryBlock.MemoryBuild) {
                    float boost = Math.min(1f, tetherBase + powFlash * 0.65f);
                    Color tc = powFlash > 0.1f ? EntangleFx.COLOR_GOLD : EntangleFx.COLOR_PURPLE;
                    EntangleFx.drawComputeTether(adj.x, adj.y, x, y, tc, boost, pi * 0.13f);
                } else {
                    int w = processorWeights.get(adj.block, 0);
                    if (w > 0) {
                        liveCompute += w;
                        float weightScale = Mathf.clamp((float) (Math.log(w + 1.0) / Math.log(61.0)), 0.35f, 1f);
                        Color tc = w >= 60 ? EntangleFx.COLOR_GOLD : (w >= 25 ? EntangleFx.COLOR_PURPLE : EntangleFx.COLOR_CYAN);
                        EntangleFx.drawComputeTether(adj.x, adj.y, x, y, tc, tetherBase * weightScale, pi * 0.19f);
                    }
                }
            }
            int effCompute = Math.max(liveCompute, lastRawCompute);

            // Central Harmonic Operator Core
            if (visualWarmup > 0.01f || powFlash > 0.01f) {
                float w = Math.max(visualWarmup, powFlash * 0.6f);
                float speed = 0.8f + (float) Math.log(effCompute + 1.0) * 0.45f;
                float now = Time.time;
                float prevZ = Draw.z();
                Draw.z(Layer.blockOver + 0.15f);
                Draw.blend(Blending.additive);

                // Soft violet core glow
                Draw.color(EntangleFx.COLOR_PURPLE, 0.24f * w);
                Fill.circle(x, y, 7.5f + 3.0f * w + powFlash * 4.5f);

                // Dual counter-rotating phase arcs
                Lines.stroke(1.4f * w);
                Draw.color(EntangleFx.COLOR_PURPLE, 0.78f * w);
                Lines.arc(x, y, 8.2f, 0.28f, now * speed);
                Lines.arc(x, y, 8.2f, 0.22f, now * speed + 180f);

                Lines.stroke(1.1f * w);
                Draw.color(EntangleFx.COLOR_CYAN, 0.76f * w);
                Lines.arc(x, y, 6.0f, 0.30f, -now * speed * 1.35f + 45f);
                Lines.arc(x, y, 6.0f, 0.24f, -now * speed * 1.35f + 225f);

                // Inner pulsing diamond lattice
                float dRad = 3.2f * w * (1f + Mathf.sin(now, 9f, 0.15f));
                Draw.color(Color.white, 0.68f * w);
                Fill.poly(x, y, 4, dRad, now * speed * 0.6f);
                Draw.color(EntangleFx.COLOR_CYAN, 0.72f * w);
                Lines.stroke(0.9f * w);
                Lines.poly(x, y, 4, dRad * 1.5f, -now * speed * 0.9f);

                // PoW golden shock ring
                if (powFlash > 0.02f) {
                    float pr = 8f + (1f - powFlash) * 14f;
                    Draw.color(EntangleFx.COLOR_GOLD, powFlash * 0.9f);
                    Lines.stroke(2.2f * powFlash);
                    Lines.circle(x, y, pr);
                }

                Draw.blend();
                Draw.reset();
                Draw.z(prevZ);
            }
        }

        @Override
        public void drawLight() {
            super.drawLight();
            if (Vars.headless) return;
            float intensity = Math.max(visualWarmup * 0.32f, powFlash * 0.55f);
            if (intensity <= 0.01f) return;
            Color lc = powFlash > 0.2f ? EntangleFx.COLOR_GOLD : EntangleFx.COLOR_PURPLE;
            Drawf.light(x, y, 42f + 18f * visualWarmup + powFlash * 20f, lc, intensity);
        }

        @Override
        public void drawSelect() {
            super.drawSelect();
            if (Vars.headless) return;
            ensureProcessorWeights();
            int sx = tileX();
            int sy = tileY();

            Draw.blend(Blending.additive);
            for (int pi = 0; pi < 12; pi++) {
                int tx = sx + PERIM_DX[pi];
                int ty = sy + PERIM_DY[pi];
                float wx = tx * Vars.tilesize;
                float wy = ty * Vars.tilesize;
                Building adj = Vars.world.build(tx, ty);
                if (adj != null && adj.team == team && adj instanceof MemoryBlock.MemoryBuild) {
                    Draw.color(EntangleFx.COLOR_GOLD, 0.85f);
                    Lines.stroke(1.4f);
                    Lines.square(wx, wy, 4.2f);
                } else if (adj != null && adj.team == team && processorWeights.get(adj.block, 0) > 0) {
                    Draw.color(EntangleFx.COLOR_CYAN, 0.82f);
                    Lines.stroke(1.3f);
                    Lines.square(wx, wy, 4.2f);
                } else if (adj == null) {
                    Draw.color(EntangleFx.COLOR_PURPLE, 0.24f);
                    Lines.stroke(0.9f);
                    Lines.square(wx, wy, 3.5f);
                }
            }
            Draw.blend();
            Draw.reset();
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
