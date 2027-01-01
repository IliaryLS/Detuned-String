package detunedstring.world.blocks.payloads;

import arc.Core;
import arc.Events;
import arc.audio.Sound;
import arc.graphics.Color;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.TextureRegion;
import arc.math.Mathf;
import arc.math.geom.Point2;
import arc.math.geom.Vec2;
import arc.struct.ObjectSet;
import arc.struct.Seq;
import arc.util.Tmp;
import arc.util.io.Reads;
import arc.util.io.Writes;
import detunedstring.DetunedStringMod;
import detunedstring.graphics.WarpPortal;
import detunedstring.graphics.WarpGroundGuide;
import detunedstring.type.WarpDamageStatus;
import detunedstring.world.blocks.entangle.EntangleNetwork;
import detunedstring.world.meta.DetunedStats;
import detunedstring.world.mcv.McvVictory;
import mindustry.Vars;
import mindustry.ai.UnitCommand;
import mindustry.ai.types.CommandAI;
import mindustry.content.Blocks;
import mindustry.content.Items;
import mindustry.core.NetServer;
import mindustry.entities.Units;
import mindustry.game.EventType;
import mindustry.game.Team;
import mindustry.gen.*;
import mindustry.graphics.Drawf;
import mindustry.graphics.Layer;
import mindustry.graphics.Pal;
import mindustry.type.Item;
import mindustry.ui.Bar;
import mindustry.world.Tile;
import mindustry.world.blocks.payloads.*;
import mindustry.world.meta.Stat;
import mindustry.world.meta.StatUnit;
import mindustry.world.meta.StatValues;

import java.nio.ByteBuffer;

import static mindustry.Vars.tilesize;

/** An instantaneous payload hand-off, or a slower, unit-only jump to open ground. */
public class WarpGateBlock extends PayloadBlock {
    public static final Vec2 batchOrder = new Vec2(-10005f, -10005f);
    public int maxPayloadSize = 5, operatorsPerTile = 1;
    public float chargeRate = 80f, energyPerTile = 360f;
    public float previewPower = 4f, openingTicks = 60f;
    public float windupTicks = 180f, dazeTicks = 90f;
    public Sound sendSound, arrivalSound;
    public TextureRegion base;
    private static final String phasePacket = "detuned-string-warp-phase";
    private static final String key = "ui.detuned-string-warp-";
    private static final ObjectSet<Building> handoffs = new ObjectSet<>();
    static final Seq<WarpGateBuild> gates = new Seq<>();

    public WarpGateBlock(String name) {
        super(name);
        commandable = rotate = sync = consumesTap = true;
        configurable = false;
        acceptsPayload = outputsPayload = acceptsUnitPayloads = true;
        hasItems = acceptsItems = hasPower = true;
        solid = rotateDraw = canOverdrive = saveConfig = false;
        config(Integer.class, (WarpGateBuild b, Integer pos) -> {
            if (pos == -1) b.clearTarget();
            else b.target(Vars.world.tile(pos));
        });
        config(Point2.class, (WarpGateBuild b, Point2 offset) ->
            b.target(Vars.world.tile(b.tileX() + offset.x, b.tileY() + offset.y)));
        configClear(WarpGateBuild::clearTarget);
    }

    @Override
    public void init() {
        itemCapacity = maxPayloadSize * maxPayloadSize * operatorsPerTile;
        consumePowerDynamic(chargeRate, (WarpGateBuild b) -> b.demand());
        super.init();
    }

    /** Resolve legacy links after every tile (including its owner) has loaded. */
    public static void registerEvents() {
        WarpNavigation.registerEvents();
        // A conveyor clears its own slot only AFTER handlePayload returns.
        // Send the two final slots together at the end of the simulation step.
        Events.on(EventType.ResetEvent.class, e -> {
            handoffs.clear();
            gates.clear();
        });
        if (!Vars.headless) Events.run(EventType.Trigger.drawOver, () -> WarpGroundGuide.draw(gates));
        Events.run(EventType.Trigger.afterGameUpdate, () -> {
            if (handoffs.isEmpty()) return;
            if (Vars.net.server() && Vars.netServer != null) {
                for (Building b : handoffs) if (b.isValid()) NetServer.syncBuilding(b);
            }
            handoffs.clear();
        });
        // Block snapshots are optional and much slower than a jump. Send only changes
        // of phase to the owning team; clients never apply a transfer from this packet.
        Events.on(EventType.ClientLoadEvent.class, event ->
            Vars.netClient.addBinaryPacketHandler(phasePacket, data -> {
                if (!Vars.net.client() || data.length != 28 || Vars.player == null) return;
                ByteBuffer in = ByteBuffer.wrap(data);
                if (Vars.world.build(in.getInt()) instanceof WarpGateBuild gate && gate.team == Vars.player.team()
                    && gate.destination == in.getInt()) {
                    gate.windup = in.getFloat();
                    gate.preview = in.getFloat();
                    gate.remoteCost = in.getInt();
                    gate.remoteFunded = in.getInt();
                    gate.energy = in.getFloat();
                }
            }));
        Events.on(EventType.WorldLoadEvent.class, event -> {
            handoffs.clear();
            gates.clear();
            for (Building building : Groups.build) {
                if (!(building instanceof WarpGateBuild gate)) continue;
                gates.add(gate);
                if (Vars.net.client() || gate.ground || gate.destination == -1) continue;
                WarpGateBuild end = gate.peer(gate.endpoint());
                if (end == null) gate.resetTarget();
                else if (end.destination == -1) end.destination = gate.pos();
                else if (end.ground || end.destination != gate.pos()) gate.resetTarget();
            }
        });
    }

    public float ringRadius() {
        return size * tilesize * 0.478f;
    }

    public float capacity() {
        return maxPayloadSize * maxPayloadSize * energyPerTile;
    }

    public int area(float diameter) {
        int side = Math.max(1, Mathf.ceil(diameter / tilesize));
        return side * side;
    }

    public int operatorCost(float diameter) {
        return area(diameter) * operatorsPerTile;
    }

    @Override
    public void setStats() {
        super.setStats();
        stats.add(Stat.powerCapacity, capacity(), StatUnit.powerUnits);
        stats.add(Stat.payloadCapacity, maxPayloadSize + " × " + maxPayloadSize);
        stats.add(DetunedStats.warpCost, table -> table.table(row -> {
            row.add(StatValues.stack(EntangleNetwork.getOperatorItem(), operatorsPerTile)).padRight(10f);
            row.add(StatUnit.powerUnits.icon + " " + StatValues.fixValue(energyPerTile));
            row.add(Core.bundle.get("stat.detuned-string-warp-volume")).color(Color.lightGray).padLeft(5f);
        }).name("detuned-string-warp-cost").left());
    }

    @Override
    public void setBars() {
        super.setBars();
        addBar("warp-charge", (WarpGateBuild b) -> new Bar(
            () -> Core.bundle.format(key + "charge", Math.round(b.energy), Math.round(capacity())),
            () -> Pal.powerBar, () -> b.energy / capacity()));
    }

    @Override
    public void load() {
        super.load();
        base = Core.atlas.find(name + "-base");
    }

    @Override
    protected TextureRegion[] icons() {
        return new TextureRegion[]{base, topRegion};
    }

    public class WarpGateBuild extends PayloadBlockBuild<Payload> {
        public int destination = -1;
        public boolean ground, releasing;
        public float energy, windup;
        private Unit pilotUnit;
        private Player pilot;
        private final GroundJump jump = new GroundJump(this, WarpGateBlock.this);
        private boolean batch;
        private boolean updating;
        private int remoteCost, remoteFunded, quotedCost = -1;
        private float preview;

        private boolean channel() {
            return enabled && !carried && destination != -1 && (ground ? free(endpoint()) : partner() != null);
        }

        public float demand() {
            if (!enabled || carried) return 0f;
            float maintain = channel() ? previewPower : 0f;
            return Mathf.clamp(maintain + (capacity() - energy) / Math.max(delta(), 0.001f), maintain, chargeRate);
        }

        // Preview is paid directly from the grid. Only the remainder enters the
        // jump buffer, so neither a full buffer nor partial supply can pay twice.
        private void updatePower() {
            boolean linked = channel();
            float received = demand() * efficiency;
            float maintain = linked ? previewPower : 0f;
            float previous = preview;
            if (linked && received + 0.0001f >= maintain) {
                preview = Math.min(openingTicks, preview + delta());
            } else {
                preview = 0f;
                stopCharging();
            }
            energy = Math.min(capacity(), energy + Math.max(0f, received - maintain) * delta());
            if (!Vars.net.client() && ((previous > 0f) != (preview > 0f)
                || (previous >= openingTicks) != (preview >= openingTicks))) syncPhase();
        }

        public float aperture() {
            return Mathf.clamp(preview / openingTicks);
        }

        public boolean previewReady() {
            return preview >= openingTicks && channel() && power.status > 0f;
        }

        @Override
        public boolean acceptItem(Building source, Item item) {
            return item == EntangleNetwork.getOperatorItem() && items.get(item) < itemCapacity;
        }

        @Override
        public int getMaximumAccepted(Item item) {
            return item == EntangleNetwork.getOperatorItem() ? itemCapacity : 0;
        }

        public Tile endpoint() {
            return destination == -1 ? null : Vars.world.tile(destination);
        }

        private WarpGateBuild peer(Tile t) {
            return t != null && t.build instanceof WarpGateBuild b && b != this && b.team == team
                && b.block == block && b.isValid() ? b : null;
        }

        private boolean free(Tile t) {
            return t != null && t.block() == Blocks.air && !t.solid();
        }

        private void abort() {
            pilotUnit = null;
            pilot = null;
            batch = false;
            preview = 0f;
            stopCharging();
            if (payload != null) releasing = true;
        }

        private WarpGateBuild partner() {
            WarpGateBuild other = ground ? null : peer(endpoint());
            return other != null && !other.ground && other.destination == pos() ? other : null;
        }

        private void clearTarget() {
            WarpGateBuild old = partner();
            resetTarget();
            // Only detach a reciprocal link. A stale reference must never break another pair.
            if (old != null) old.resetTarget();
        }

        private void resetTarget() {
            abort();
            destination = -1;
            ground = false;
        }

        private void target(Tile t) {
            if (t == null) return;
            if (t.build == this) {
                clearTarget();
                return;
            }
            WarpGateBuild other = peer(t);
            if (other == null && !free(t)) return;
            int pos = other == null ? t.pos() : other.pos();
            if (other == null ? ground && destination == pos : partner() == other) return;
            clearTarget();
            if (other != null) {
                other.clearTarget();
                other.destination = pos();
            }
            destination = pos;
            ground = other == null;
        }

        @Override
        public void onCommand(Vec2 pos) {
            if (pos != null && pos.within(batchOrder, 0.5f)) {
                if (Vars.net.client() || !ground || !available()) return;
                jump.plan(null, true);
                batch = jump.funded > 0;
                return;
            }
            if (pos != null && Float.isFinite(pos.x) && Float.isFinite(pos.y)) target(Vars.world.tileWorld(pos.x, pos.y));
        }

        @Override
        public Point2 config() {
            return destination == -1 ? null : Point2.unpack(destination).sub(tileX(), tileY());
        }

        @Override
        public void add() {
            super.add();
            if (added) gates.addUnique(this);
        }

        @Override
        public void remove() {
            gates.remove(this, true);
            super.remove();
        }

        @Override
        public void onRemoved() {
            clearTarget();
            super.onRemoved();
        }

        @Override
        public void pickedUp() {
            clearTarget();
            super.pickedUp();
        }

        @Override
        public void changeTeam(Team next) {
            if (next != team) clearTarget();
            super.changeTeam(next);
        }

        /** Show the active charge first, then approaching cargo or a single intended unit. */
        public int previewOperators() {
            quotedCost = -1;
            if (releasing || destination == -1) return 0;
            if (ground) {
                if (Vars.net.client() && remoteCost > 0) {
                    quotedCost = remoteFunded;
                    return remoteCost;
                }
                jump.plan(pilotUnit, batch || payload == null);
                if (jump.requested > 0) {
                    quotedCost = jump.funded;
                    return jump.requested;
                }
            }
            if (pilotUnit != null) return operatorCost(pilotUnit.hitSize);
            if (remoteCost > 0) return remoteCost;
            if (payload != null) return operatorCost(payload.size());
            for (Building source : proximity) {
                if (!feedsGate(source)) continue;
                Payload next = source.getPayload();
                if (next != null && (!ground || next instanceof UnitPayload) && next.size() <= maxPayloadSize * tilesize)
                    return operatorCost(next.size());
            }
            if (ground) {
                Unit local = Vars.player == null || Vars.player.dead() ? null : Vars.player.unit();
                return local != null && local.within(this, ringRadius()) && local.type.allowedInPayloads
                    && local.hitSize <= maxPayloadSize * tilesize ? operatorCost(local.hitSize) : 0;
            }
            Unit unit = Units.closest(team, x, y, (size + 2f) * tilesize, u ->
                u.controller() instanceof CommandAI ai && ai.currentCommand() == UnitCommand.enterPayloadCommand
                    && (ai.targetBuild == this || (ai.targetPos != null &&
                        Vars.world.buildWorld(ai.targetPos.x, ai.targetPos.y) == this)));
            if (unit == null && Vars.control != null && Vars.control.input.commandMode
                && Vars.control.input.selectedUnits.size == 1) unit = Vars.control.input.selectedUnits.first();
            if (unit == null && Vars.player != null && !Vars.player.dead()
                && Vars.player.unit().within(this, (size * 0.5f + 2f) * tilesize)) unit = Vars.player.unit();
            return unit != null && unit.team == team && unit.type.allowedInPayloads && unit.hitSize <= maxPayloadSize * tilesize
                ? operatorCost(unit.hitSize) : 0;
        }

        public int fundedOperators(int requested) {
            if (quotedCost >= 0) return quotedCost;
            return items.get(EntangleNetwork.getOperatorItem()) >= requested
                && energy >= requested * energyPerTile / operatorsPerTile ? requested : 0;
        }

        private void syncPhase() {
            if (!Vars.net.server()) return;
            byte[] data = ByteBuffer.allocate(28).putInt(pos()).putInt(destination).putFloat(windup)
                .putFloat(preview).putInt(remoteCost).putInt(remoteFunded).putFloat(energy).array();
            for (Player player : Groups.player) {
                if (player.team() == team && player.con != null) Call.clientBinaryPacketReliable(player.con, phasePacket, data);
            }
        }

        private void stopCharging() {
            if (windup == 0f) return;
            windup = 0f;
            remoteCost = remoteFunded = 0;
            syncPhase();
        }

        public boolean previewActive() {
            return preview > 0f && channel() && power.status > 0f;
        }

        // A live pilot stays in the world. Synchronize its charge for spectators without
        // persisting an active player reference (or a pending jump) in a save.
        @Override
        public void writeSync(Writes w) {
            super.writeSync(w);
            w.i(remoteCost);
            w.i(remoteFunded);
        }

        @Override
        public void readSync(Reads r, byte revision) {
            super.readSync(r, revision);
            remoteCost = r.i();
            remoteFunded = r.i();
        }

        private boolean affordable(float diameter) {
            int tiles = area(diameter);
            return energy >= tiles * energyPerTile && items.get(EntangleNetwork.getOperatorItem()) >= operatorCost(diameter);
        }

        private boolean available() {
            return previewReady() && !batch && payload == null && pilotUnit == null && remoteCost == 0 && isValid();
        }

        boolean open(Tile t, Unit unit) {
            if (!free(t) || unit == null) return false;
            if (unit.solidity() != null && unit.solidity().solid(t.x, t.y)) return false;
            float d = Math.max(unit.hitSize, tilesize);
            return !Units.anyEntities(t.worldx() - d / 2f, t.worldy() - d / 2f, d, d,
                u -> u != unit && u.isFlying() == unit.isFlying());
        }

        private boolean ready(float diameter, Unit unit) {
            if (!available() || diameter <= 0f || diameter > maxPayloadSize * tilesize || !affordable(diameter)) return false;
            Tile end = endpoint();
            if (ground) return open(end, unit);
            WarpGateBuild other = partner();
            return other != null && other.available();
        }

        @Override
        public boolean acceptUnitPayload(Unit unit) {
            return unit != null && unit.team == team && !unit.dead && unit.type.allowedInPayloads && ready(unit.hitSize, unit);
        }

        boolean routeOpen() {
            return !ground && destination != -1 && ready(tilesize, null);
        }

        WarpGateBuild routeExit(Unit unit) {
            if (ground || !acceptUnitPayload(unit)) return null;
            WarpGateBuild other = partner();
            return Vars.world.isInMapArea(tile.x, tile.y) && WarpTravelCost.passable(unit, other.tile) ? other : null;
        }

        // Keep the live entity and its orders. A payload transfer would clear its
        // command queue and could hand the unit to a belt at the other end.
        boolean routeUnit(Unit unit, WarpGateBuild exit) {
            if (Vars.net.client() || !unit.isValid() || !unit.within(this, ringRadius())
                || exit == null || routeExit(unit) != exit) return false;
            moveUnit(unit, exit.x, exit.y);
            pay(area(unit.hitSize), exit.x, exit.y);
            return true;
        }

        @Override
        public boolean acceptPayload(Building from, Payload value) {
            if (from == null || from.team != team || value == null || value.isDead()) return false;
            if (from != this && relativeTo(from) == rotation) return false;
            if (value instanceof UnitPayload u) return acceptUnitPayload(u.unit);
            return value instanceof BuildPayload b && b.build.team == team && !ground && ready(value.size(), null);
        }

        @Override
        public void handlePayload(Building from, Payload value) {
            if (Vars.net.client() || !acceptPayload(from, value)) return;
            super.handlePayload(from, value);
            releasing = false;
            batch = ground && from == this && value instanceof UnitPayload;
            if (from == this) {
                // A unit which entered voluntarily is already at the aperture.
                payVector.setZero();
                updatePayload();
                if (!ground) transmit(value, null);
            } else {
                // A conveyor may already have wrapped its animation to the start
                // of the next step. Take the hand-off at the common edge instead.
                float half = size * tilesize / 2f;
                payVector.set(from).sub(this).clamp(-half, -half, half, half);
                updatePayload();
                syncHandoff(from);
            }
            if (payload != null) McvVictory.checkTransit(this);
        }

        private void syncHandoff(Building other) {
            if (!Vars.net.server()) return;
            handoffs.add(this);
            if (other != null) handoffs.add(other);
        }

        private boolean payloadPort(Building other) {
            return other != null && (other.block.acceptsPayload || other.block.outputsPayload);
        }

        private boolean feedsGate(Building source) {
            if (source.team != team || !source.block.outputsPayload || relativeTo(source) == rotation) return false;
            if (source instanceof PayloadConveyor.PayloadConveyorBuild belt) return belt.next == this;
            return !source.block.rotate || !source.block.outputFacing || source.front() == this;
        }

        private boolean outputConnected(Building out) {
            return payloadPort(out) && out.team == team && !out.payloadCheck(rotation);
        }

        @Override
        public boolean movePayload(Payload cargo) {
            Building out = front();
            if (!outputConnected(out)) return false;
            if (!super.movePayload(cargo)) return false;
            syncHandoff(out);
            return true;
        }

        // Keep the player's real unit attached throughout a jump, so the native
        // respawn timer never starts and commands/cargo stay on the same entity.
        @Override
        public boolean canControlSelect(Unit unit) {
            // CommandAI uses this same predicate before calling unitEnteredPayload.
            if (unit != null && !unit.isPlayer()) {
                return unit.controller() instanceof CommandAI ai && ai.currentCommand() == UnitCommand.enterPayloadCommand
                    && (!ground || unit.within(this, ringRadius())) && super.canControlSelect(unit);
            }
            return unit != null && unit.tileOn() != null && unit.tileOn().build == this
                && (!ground || unit.within(this, ringRadius())) && acceptUnitPayload(unit);
        }

        @Override
        public void onControlSelect(Unit unit) {
            if (Vars.net.client() || !canControlSelect(unit) || !unit.isPlayer()) return;
            if (ground) {
                batch = true;
                pilot = unit.getPlayer();
                pilotUnit = unit;
                windup = 0f;
            } else {
                transmit(new UnitPayload(unit), unit.getPlayer());
            }
        }

        @Override
        public void update() {
            // Vanilla conveyors also call next.updateTile() before offering
            // cargo. Only the gate's own update may advance power and movement.
            updating = true;
            try {
                super.update();
            } finally {
                updating = false;
            }
        }

        @Override
        public void updateTile() {
            if (!updating) return;
            super.updateTile();
            updatePower();
            if (Vars.net.client()) {
                if (payload != null && releasing) {
                    payVector.approach(Tmp.v1.trns(rotdeg(), size * tilesize / 2f), payloadSpeed * delta());
                } else if (payload != null && previewReady() && !hasArrived()) {
                    moveInPayload();
                }
                if (previewReady() && windup > 0f) windup = Math.min(windup + delta(), windupTicks);
                return;
            }
            if (payload == null) releasing = false;
            if (releasing) {
                moveOutPayload();
                if (payload == null) releasing = false;
                return;
            }
            if (pilotUnit != null && (pilot == null || pilot.unit() != pilotUnit || pilotUnit.team != team
                || !pilotUnit.isValid() || pilotUnit.tileOn() == null || pilotUnit.tileOn().build != this || !pilotUnit.within(this, ringRadius()))) {
                abort();
                return;
            }
            if (!previewReady()) return;
            if (payload != null && !hasArrived() && !moveInPayload()) return;
            if (pilotUnit == null && payload == null && !batch) {
                stopCharging();
                WarpGateBuild other = partner();
                if (other != null && other.available() && affordable(tilesize)) WarpMissiles.scan(this);
                return;
            }
            if (!ground) {
                if (payload != null) transmit(payload, null);
                return;
            }
            jump.plan(pilotUnit, batch);
            if (jump.requested == 0) {
                abort();
                return;
            }
            if (jump.funded == 0 || (payload instanceof UnitPayload held && !open(endpoint(), held.unit))) {
                stopCharging();
                return;
            }
            boolean changed = windup == 0f || jump.requested != remoteCost || jump.funded != remoteFunded;
            windup = Math.min(windup + delta(), windupTicks);
            remoteCost = jump.requested;
            remoteFunded = jump.funded;
            if (changed) syncPhase();
            if (windup >= windupTicks) landGroup();
        }

        private void landGroup() {
            Tile end = endpoint();
            int damageTicks = WarpDamageStatus.durationTicks(dst(end.worldx(), end.worldy()) / tilesize);
            int area = 0;
            if (payload instanceof UnitPayload held) {
                held.set(end.worldx(), end.worldy(), held.rotation());
                if (!held.dump()) {
                    updatePayload();
                    stopCharging();
                    return;
                }
                area = area(held.size());
                applyLanding(held.unit, damageTicks);
            }
            area += jump.land(end, payload != null, damageTicks);
            if (payload != null) syncHandoff(null);
            payload = null;
            pilot = null;
            pilotUnit = null;
            batch = false;
            windup = 0f;
            remoteCost = remoteFunded = 0;
            if (area > 0) pay(area, end.worldx(), end.worldy());
            else syncPhase();
        }

        void applyLanding(Unit unit, int damageTicks) {
            // Death effects also inspect the item type after clearItem() zeroes the amount.
            unit.stack.set(Items.copper, 0);
            unit.apply(Vars.content.statusEffect(DetunedStringMod.name("warp-damage")), damageTicks);
            unit.apply(Vars.content.statusEffect(DetunedStringMod.name("daze")), dazeTicks);
        }

        void moveUnit(Unit unit, float tx, float ty) {
            Player driver = unit.getPlayer();
            unit.set(tx, ty);
            unit.vel.setZero();
            if (unit.trail != null) unit.trail.clear();
            unit.updateLastPosition();
            unit.snapInterpolation();
            unit.snapSync();
            if (driver == null) return;
            driver.set(unit);
            if (driver == Vars.player && !Vars.headless) Core.camera.position.set(tx, ty);
            if (Vars.net.server() && driver.con != null) {
                Call.setPosition(driver.con, tx, ty);
                Call.setCameraPosition(driver.con, tx, ty);
            }
        }

        private void transmit(Payload cargo, Player driver) {
            WarpGateBuild other = partner();
            Unit unit = cargo instanceof UnitPayload u ? u.unit : null;
            if (!previewReady() || !affordable(cargo.size()) || other == null || !other.available()) return;
            if (driver != null) {
                if (unit == null || unit != driver.unit() || driver.team() != team) return;
                moveUnit(unit, other.x, other.y);
            } else {
                // Arrival is output-only, even if the two gates target one another.
                other.payload = cargo;
                other.releasing = true;
                other.payVector.setZero();
                other.payRotation = other.rotdeg();
                other.updatePayload();
                Building belt = other.front();
                if (unit != null && !payloadPort(belt) && cargo.dump()) {
                    other.payload = null;
                    other.releasing = false;
                } else {
                    McvVictory.checkTransit(other);
                }
                syncHandoff(other);
            }

            payload = null;
            pay(area(cargo.size()), other.x, other.y);
        }

        WarpGateBuild missileExit(float diameter) {
            return !ground && ready(diameter, null) ? partner() : null;
        }

        void pay(int area, float tx, float ty) {
            energy -= energyPerTile * area;
            Item op = EntangleNetwork.getOperatorItem();
            EntangleNetwork.setItemSynced(this, op, items.get(op) - area * operatorsPerTile);
            syncPhase();
            WarpPortal.jump(this, tx, ty);
        }

        @Override
        public Payload takePayload() {
            releasing = batch = false;
            stopCharging();
            return super.takePayload();
        }

        // Unlike a reconstructor, an unconnected gate keeps its original rim.
        // Inspect actual neighbours so an off-centre 3x3 belt can feed a 9x9 gate.
        public int payloadPorts() {
            int mask = outputConnected(front()) ? 1 << rotation : 0;
            for (Building source : proximity) {
                if (feedsGate(source)) mask |= 1 << relativeTo(source);
            }
            return mask;
        }

        public void drawBase() {
            Draw.rect(base, x, y);
            int mask = payloadPorts();
            for (int side = 0; side < 4; side++) {
                if ((mask & (1 << side)) == 0) continue;
                if (side == rotation) Draw.rect(outRegion, x, y, rotdeg());
                else Draw.rect(inRegion, x, y, side * 90f - 180f);
            }
        }

        @Override
        public void draw() {
            float z = Draw.z();
            drawBase();
            Tile end = endpoint();
            if (Vars.player != null && Vars.player.team() == team && channel()) {
                if (previewActive()) WarpPortal.draw(this, end, windup / windupTicks);
                WarpPortal.drawCost(this);
            }
            if (releasing || !ground || !hasArrived() || !previewActive()) drawPayload();
            Draw.z(Layer.blockOver + 0.1f);
            Draw.rect(topRegion, x, y);
            Draw.z(z);
            drawTeamTop();
        }

        private void drawTarget() {
            Tile end = endpoint();
            if (ground || end == null) return;
            Drawf.square(end.worldx(), end.worldy(), block.size * tilesize / 2f + 1f, WarpPortal.violet);
        }

        @Override
        public void drawSelect() {
            super.drawSelect();
            drawTarget();
        }

        @Override
        public byte version() {
            return 4;
        }

        @Override
        public void write(Writes w) {
            super.write(w);
            w.i(destination);
            w.bool(ground);
            w.f(energy);
            w.bool(releasing);
            w.f(windup);
            w.f(preview);
            w.bool(batch && pilotUnit == null);
        }

        @Override
        public void read(Reads r, byte revision) {
            super.read(r, revision);
            destination = r.i();
            pilot = null;
            pilotUnit = null;
            preview = 0f;
            if (revision < 2) {
                // Old PayloadMassDriver: preserve its link and eject any buffered payload locally.
                r.f();
                r.b();
                if (revision == 1) {
                    r.f();
                    r.f();
                    r.bool();
                    r.bool();
                }
                ground = false;
                energy = windup = 0f;
                releasing = payload != null;
            } else {
                ground = r.bool();
                energy = Mathf.clamp(r.f(), 0f, capacity());
                releasing = r.bool();
                windup = r.f();
                if (revision >= 3) preview = Mathf.clamp(r.f(), 0f, openingTicks);
                batch = revision >= 4 && r.bool();
                if (!Vars.net.client() && payload == null && !batch) windup = 0f;
            }
        }
    }
}
