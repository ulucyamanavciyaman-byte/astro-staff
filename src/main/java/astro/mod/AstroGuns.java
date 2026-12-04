package astro.mod;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Astro Guns: ~100 real-world guns + OP weapons (orbital strike, nuke, railgun, black hole...).
 * Server-side only: guns are carrot_on_a_stick items with a 3D model from the Astro resource pack.
 * Only obtainable with /gun give (OWNER / ADMIN / console).
 *   Right-click = shoot (hold for automatic guns), Shift + right-click = reload,
 *   Shift with a scoped sniper = zoom. Reload is automatic when the magazine is empty.
 */
public final class AstroGuns {
    private AstroGuns() { }

    // ------------------------------------------------------------------ data
    record Gun(String id, String name, String kind, float dmg, int delay, int mag, int reload, float spread, int pellets,
               double range, boolean auto, String sound, float power, boolean zoom, boolean op, String arch) { }

    static final Map<String, Gun> GUNS = new LinkedHashMap<>();
    static int MODEL = 1;
    static boolean BLOCK_DAMAGE = true;
    private static final Path CFG = Paths.get("config", "astro_guns.txt");

    private static final class St { long lastUse = -100; long next = 0; long reloadEnd = 0; String reloading = ""; long hud = 0; }
    private static final Map<UUID, St> ST = new HashMap<>();
    private static final Map<String, Integer> AMMO = new HashMap<>();

    private static final class Task { int ticks; final Runnable r; Task(int t, Runnable r) { ticks = t; this.r = r; } }
    private static final List<Task> TASKS = new ArrayList<>();
    static void later(int ticks, Runnable r) { TASKS.add(new Task(ticks, r)); }

    private static final class Proj {
        ServerLevel level; Vec3 pos, vel; UUID owner; String ownerName; Gun gun; String kind; int age; Vec3 target; float power;
    }
    private static final List<Proj> PROJ = new ArrayList<>();

    private static final class Hole { ServerLevel level; Vec3 pos; int age; UUID owner; }
    private static final List<Hole> HOLES = new ArrayList<>();

    private static MinecraftServer SERVER;

    // ------------------------------------------------------------------ helpers
    private static String f(double d) { return String.format(Locale.ROOT, "%.2f", d); }

    private static void run(MinecraftServer server, String command) {
        try {
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack().withSuppressedOutput(), command);
        } catch (Exception ignored) { }
    }

    private static String dimId(ServerLevel level) {
        String s = String.valueOf(level.dimension());
        int i = s.lastIndexOf(" / ");
        if (i >= 0) s = s.substring(i + 3);
        return s.replace("]", "").trim();
    }

    private static void at(ServerLevel level, Vec3 p, String command) {
        run(level.getServer(), "execute in " + dimId(level) + " positioned " + f(p.x) + " " + f(p.y) + " " + f(p.z) + " run " + command);
    }

    private static void sound(ServerLevel level, Vec3 p, String id, double vol, double pitch) {
        at(level, p, "playsound " + id + " master @a ~ ~ ~ " + f(vol) + " " + f(pitch));
    }

    private static void part(ServerLevel level, ParticleOptions t, Vec3 p, int n, double d, double speed) {
        level.sendParticles(t, p.x, p.y, p.z, n, d, d, d, speed);
    }

    private static Gun gunOf(ItemStack s) {
        if (s == null || s.isEmpty()) return null;
        CustomData cd = s.get(DataComponents.CUSTOM_DATA);
        if (cd == null) return null;
        String id = cd.copyTag().getStringOr("astro_gun", "");
        return id.isEmpty() ? null : GUNS.get(id);
    }

    private static St st(ServerPlayer p) { return ST.computeIfAbsent(p.getUUID(), k -> new St()); }
    private static String ak(ServerPlayer p, Gun g) { return p.getUUID() + "/" + g.id(); }
    private static int ammo(ServerPlayer p, Gun g) { return AMMO.getOrDefault(ak(p, g), g.mag()); }

    private static boolean allowed(CommandSourceStack src) {
        ServerPlayer p = src.getPlayer();
        if (p == null) return true; // console / command blocks
        var team = src.getServer().getScoreboard().getPlayersTeam(p.getScoreboardName());
        return team != null && (team.getName().equals("astro_owner") || team.getName().equals("rank_admin"));
    }

    private static void actionbar(ServerPlayer p, String text, String color) {
        run(p.level().getServer(), "title " + p.getStringUUID() + " actionbar {\"text\":\"" + text.replace("\"", "'") + "\",\"color\":\"" + color + "\"}");
    }

    private static void hud(ServerPlayer p, Gun g) {
        St s = st(p);
        if (s.reloadEnd > 0) { actionbar(p, g.name() + "  ⟳ reloading...", "yellow"); return; }
        int a = ammo(p, g);
        String bar;
        if (g.mag() <= 12) bar = "▮".repeat(Math.max(0, a)) + "▯".repeat(Math.max(0, g.mag() - a));
        else bar = a + " / " + g.mag();
        actionbar(p, g.name() + "  " + bar, a == 0 ? "red" : (g.op() ? "light_purple" : "gold"));
    }

    private static Vec3 spreadDir(ServerPlayer p, float spreadDeg) {
        Vec3 l = p.getLookAngle();
        if (spreadDeg <= 0) return l;
        RandomSource r = p.getRandom();
        double s = Math.tan(Math.toRadians(spreadDeg));
        return l.add((r.nextDouble() - .5) * 2 * s, (r.nextDouble() - .5) * 2 * s, (r.nextDouble() - .5) * 2 * s).normalize();
    }

    private static boolean canHit(Entity e, UUID shooter) {
        if (!(e instanceof LivingEntity le) || !le.isAlive() || e.isSpectator()) return false;
        if (e.getUUID().equals(shooter)) return false;
        return !(e instanceof ServerPlayer sp && sp.isCreative());
    }

    private static java.lang.reflect.Field IFRAMES;
    private static void resetIFrames(Entity e) {
        try {
            if (IFRAMES == null) { IFRAMES = Entity.class.getDeclaredField("invulnerableTime"); IFRAMES.setAccessible(true); }
            IFRAMES.setInt(e, 0);
        } catch (Throwable ignored) { }
    }

    private static void damage(ServerLevel level, Entity target, float amount, UUID shooter, boolean resetIFrames) {
        if (resetIFrames) resetIFrames(target);
        run(level.getServer(), "damage " + target.getStringUUID() + " " + f(amount) + " minecraft:player_attack"
                + (shooter != null ? " by " + shooter : ""));
    }

    private static void push(Entity e, Vec3 v) {
        e.setDeltaMovement(Vec3.ZERO);
        e.push(v.x, v.y, v.z);
        if (e instanceof ServerPlayer sp) sp.connection.send(new ClientboundSetEntityMotionPacket(sp));
    }

    /** where a straight shot hits a block (or the end of the range) */
    private static Vec3 blockEnd(ServerLevel level, Entity shooter, Vec3 from, Vec3 to) {
        BlockHitResult bh = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, shooter));
        return bh.getType() == HitResult.Type.MISS ? to : bh.getLocation();
    }

    private record EHit(Entity e, Vec3 at, double dist) { }

    /** entities along the segment, nearest first */
    private static List<EHit> entitiesOn(ServerLevel level, Entity shooter, Vec3 from, Vec3 to, double inflate) {
        List<EHit> out = new ArrayList<>();
        for (Entity e : level.getEntities(shooter, new AABB(from, to).inflate(1.5), x -> canHit(x, shooter.getUUID()))) {
            Optional<Vec3> h = e.getBoundingBox().inflate(inflate).clip(from, to);
            h.ifPresent(v -> out.add(new EHit(e, v, v.distanceTo(from))));
        }
        out.sort((a, b) -> Double.compare(a.dist(), b.dist()));
        return out;
    }

    private static void trail(ServerLevel level, ParticleOptions t, Vec3 from, Vec3 to, double step) {
        Vec3 d = to.subtract(from);
        double len = d.length();
        if (len < 0.01) return;
        Vec3 u = d.scale(1 / len);
        for (double i = 1.2; i < len; i += step) {
            Vec3 p = from.add(u.scale(i));
            level.sendParticles(t, p.x, p.y, p.z, 1, 0, 0, 0, 0);
        }
    }

    private static boolean breakable(ServerLevel level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        return !s.isAir() && !s.is(Blocks.BEDROCK) && !s.is(Blocks.END_PORTAL_FRAME) && !s.is(Blocks.BARRIER)
                && level.getBlockEntity(p) == null && !level.isOutsideBuildHeight(p);
    }

    private static void boom(ServerLevel level, Entity source, Vec3 p, float power) {
        level.explode(source, p.x, p.y, p.z, power, BLOCK_DAMAGE ? Level.ExplosionInteraction.TNT : Level.ExplosionInteraction.NONE);
    }

    private static Vec3 ground(ServerLevel level, double x, double z) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z));
        return new Vec3(x, y, z);
    }

    // ------------------------------------------------------------------ sounds
    private static void shotSound(ServerLevel level, Vec3 p, Gun g) {
        switch (g.sound()) {
            case "pistol" -> sound(level, p, "minecraft:entity.firework_rocket.blast", 1.6, 1.7);
            case "smg" -> sound(level, p, "minecraft:entity.firework_rocket.blast", 1.3, 2.0);
            case "rifle" -> { sound(level, p, "minecraft:entity.generic.explode", 0.5, 1.9); sound(level, p, "minecraft:entity.firework_rocket.blast", 1.4, 1.4); }
            case "heavy" -> { sound(level, p, "minecraft:entity.generic.explode", 0.9, 1.4); sound(level, p, "minecraft:entity.firework_rocket.large_blast", 1.2, 1.2); }
            case "sniper" -> { sound(level, p, "minecraft:entity.generic.explode", 1.6, 1.1); sound(level, p, "minecraft:entity.firework_rocket.large_blast", 2.0, 0.8); }
            case "shotgun" -> { sound(level, p, "minecraft:entity.generic.explode", 1.1, 1.25); sound(level, p, "minecraft:entity.firework_rocket.large_blast", 1.4, 1.0); }
            case "minigun" -> sound(level, p, "minecraft:entity.firework_rocket.blast", 0.9, 2.0);
            case "rocket" -> { sound(level, p, "minecraft:entity.firework_rocket.launch", 2.0, 0.6); sound(level, p, "minecraft:item.firecharge.use", 1.5, 0.7); }
            case "launcher" -> sound(level, p, "minecraft:item.crossbow.shoot", 1.5, 0.6);
            case "flame" -> sound(level, p, "minecraft:item.firecharge.use", 0.6, 1.4);
            case "bow" -> sound(level, p, "minecraft:item.crossbow.shoot", 1.2, 1.0);
            case "zap" -> sound(level, p, "minecraft:block.beacon.deactivate", 1.2, 2.0);
            case "nail" -> sound(level, p, "minecraft:block.anvil.place", 0.4, 2.0);
            case "laser" -> sound(level, p, "minecraft:block.beacon.activate", 0.7, 2.0);
            case "rail" -> sound(level, p, "minecraft:entity.warden.sonic_boom", 2.0, 1.5);
            case "thunder" -> sound(level, p, "minecraft:entity.lightning_bolt.thunder", 1.0, 1.6);
            default -> sound(level, p, "minecraft:block.beacon.power_select", 1.5, 1.2);
        }
    }

    private static float recoil(Gun g) {
        return switch (g.sound()) {
            case "sniper" -> 3.0f; case "shotgun" -> 2.5f; case "heavy" -> 1.6f; case "rocket" -> 3.5f;
            case "rifle" -> 0.5f; case "smg", "minigun", "pistol" -> 0.35f; default -> 0f;
        };
    }

    // ------------------------------------------------------------------ reload
    private static void startReload(ServerPlayer p, Gun g) {
        St s = st(p);
        if (s.reloadEnd > 0 || ammo(p, g) >= g.mag()) return;
        long now = p.level().getServer().getTickCount();
        s.reloadEnd = now + g.reload();
        s.reloading = g.id();
        sound((ServerLevel) p.level(), p.position(), "minecraft:block.iron_trapdoor.open", 0.8, 1.6);
        hud(p, g);
    }

    // ------------------------------------------------------------------ firing
    private static void fire(ServerPlayer p, Gun g) {
        ServerLevel level = (ServerLevel) p.level();
        St s = st(p);
        long now = level.getServer().getTickCount();
        if (s.reloadEnd > 0 || now < s.next) return;
        int a = ammo(p, g);
        if (a <= 0) { startReload(p, g); return; }
        AMMO.put(ak(p, g), a - 1);
        s.next = now + Math.max(1, g.delay());

        Vec3 eye = p.getEyePosition();
        Vec3 look = p.getLookAngle();
        Vec3 muzzle = eye.add(look.scale(0.8)).add(0, -0.15, 0);
        shotSound(level, eye, g);
        part(level, ParticleTypes.SMOKE, muzzle, 3, 0.05, 0.01);

        switch (g.kind()) {
            case "hit", "laser" -> {
                for (int i = 0; i < Math.max(1, g.pellets()); i++) hitscan(p, level, g, eye, spreadDir(p, g.spread()));
            }
            case "taser" -> hitscan(p, level, g, eye, look);
            case "rail", "deathray" -> rail(p, level, g, eye, look);
            case "thunder" -> {
                Vec3 end = hitscan(p, level, g, eye, look);
                if (end != null) at(level, end, "summon minecraft:lightning_bolt ~ ~ ~");
            }
            case "flame" -> flame(p, level, g, eye, look);
            case "orbital", "airstrike", "meteor" -> designate(p, level, g, eye, look);
            default -> launch(p, level, g, muzzle, look);
        }
        float rc = recoil(g);
        if (rc > 0) run(level.getServer(), "rotate " + p.getStringUUID() + " ~" + f((p.getRandom().nextDouble() - .5) * rc * .4) + " ~-" + f(rc));
        if (a - 1 <= 0) startReload(p, g);
        else hud(p, g);
    }

    /** a normal bullet: returns where it ended */
    private static Vec3 hitscan(ServerPlayer p, ServerLevel level, Gun g, Vec3 eye, Vec3 dir) {
        Vec3 to = eye.add(dir.scale(g.range()));
        Vec3 end = blockEnd(level, p, eye, to);
        List<EHit> hits = entitiesOn(level, p, eye, end, 0.25);
        boolean laser = g.kind().equals("laser");
        if (!hits.isEmpty()) {
            EHit h = hits.get(0);
            end = h.at();
            float dmg = g.dmg();
            boolean head = h.e() instanceof LivingEntity le && h.at().y > le.getEyeY() - 0.28;
            if (head) {
                dmg *= 1.6f;
                part(level, ParticleTypes.CRIT, h.at(), 8, 0.15, 0.3);
                run(level.getServer(), "playsound minecraft:entity.arrow.hit_player master " + p.getStringUUID() + " ~ ~ ~ 0.6 1.6");
            }
            damage(level, h.e(), dmg, p.getUUID(), true);
            part(level, ParticleTypes.DAMAGE_INDICATOR, h.at(), 3, 0.1, 0.1);
            if (laser) h.e().igniteForSeconds(2f);
            if (g.kind().equals("taser")) {
                run(level.getServer(), "effect give " + h.e().getStringUUID() + " minecraft:slowness 3 6 true");
                run(level.getServer(), "effect give " + h.e().getStringUUID() + " minecraft:nausea 4 0 true");
                part(level, ParticleTypes.ELECTRIC_SPARK, h.at(), 30, 0.4, 0.2);
            }
        } else if (end.distanceTo(to) > 0.01) {
            part(level, ParticleTypes.POOF, end, 2, 0.05, 0.02);
            part(level, ParticleTypes.CRIT, end, 4, 0.05, 0.15);
        }
        Vec3 start = eye.add(dir.scale(1.0)).add(0, -0.12, 0);
        if (laser) trail(level, ParticleTypes.FLAME, start, end, 0.6);
        else if (g.kind().equals("taser")) trail(level, ParticleTypes.ELECTRIC_SPARK, start, end, 0.4);
        else if (g.kind().equals("thunder")) trail(level, ParticleTypes.ELECTRIC_SPARK, start, end, 0.8);
        else trail(level, ParticleTypes.CRIT, start, end, g.sound().equals("sniper") ? 0.8 : 2.4);
        return end;
    }

    private static void rail(ServerPlayer p, ServerLevel level, Gun g, Vec3 eye, Vec3 dir) {
        Vec3 to = eye.add(dir.scale(g.range()));
        boolean death = g.kind().equals("deathray");
        for (EHit h : entitiesOn(level, p, eye, to, 0.6)) {
            damage(level, h.e(), g.dmg(), p.getUUID(), true);
            part(level, death ? ParticleTypes.SONIC_BOOM : ParticleTypes.ELECTRIC_SPARK, h.at(), death ? 1 : 25, 0.3, 0.3);
            push(h.e(), dir.scale(death ? 3 : 1.5).add(0, 0.4, 0));
        }
        Vec3 start = eye.add(dir.scale(1.2)).add(0, -0.12, 0);
        trail(level, ParticleTypes.END_ROD, start, to, 0.5);
        trail(level, death ? ParticleTypes.FLAME : ParticleTypes.ELECTRIC_SPARK, start, to, 0.35);
        if (death) for (double i = 3; i < g.range(); i += 6) { Vec3 q = start.add(dir.scale(i)); part(level, ParticleTypes.SONIC_BOOM, q, 1, 0, 0); }
        at(level, eye, "playsound minecraft:entity.lightning_bolt.impact master @a ~ ~ ~ 1.5 1.8");
    }

    private static void flame(ServerPlayer p, ServerLevel level, Gun g, Vec3 eye, Vec3 dir) {
        RandomSource r = p.getRandom();
        Vec3 start = eye.add(dir.scale(1.0)).add(0, -0.2, 0);
        for (int i = 0; i < 8; i++) {
            Vec3 v = dir.add((r.nextDouble() - .5) * .3, (r.nextDouble() - .5) * .3, (r.nextDouble() - .5) * .3).normalize();
            level.sendParticles(ParticleTypes.FLAME, start.x, start.y, start.z, 0, v.x, v.y, v.z, 0.6 + r.nextDouble() * 0.4);
        }
        if (r.nextInt(3) == 0) level.sendParticles(ParticleTypes.LARGE_SMOKE, start.x, start.y, start.z, 0, dir.x, dir.y + .1, dir.z, 0.3);
        Vec3 to = eye.add(dir.scale(g.range()));
        for (Entity e : level.getEntities(p, new AABB(eye, to).inflate(3), x -> canHit(x, p.getUUID()))) {
            Vec3 c = e.getBoundingBox().getCenter().subtract(eye);
            double d = c.length();
            if (d > g.range() || d < 0.1) continue;
            if (c.normalize().dot(dir) < 0.9) continue;
            e.igniteForSeconds(5f);
            damage(level, e, g.dmg(), p.getUUID(), false);
        }
        Vec3 end = blockEnd(level, p, eye, to);
        if (BLOCK_DAMAGE && end.distanceTo(to) > 0.01 && r.nextInt(6) == 0) {
            BlockPos fire = BlockPos.containing(end.subtract(dir.scale(0.3)));
            if (level.getBlockState(fire).isAir()) level.setBlock(fire, Blocks.FIRE.defaultBlockState(), 3);
        }
    }

    private static void launch(ServerPlayer p, ServerLevel level, Gun g, Vec3 muzzle, Vec3 dir) {
        Proj pr = new Proj();
        pr.level = level; pr.pos = muzzle; pr.owner = p.getUUID(); pr.ownerName = p.getName().getString();
        pr.gun = g; pr.kind = g.kind(); pr.power = g.power();
        double speed = switch (g.kind()) {
            case "rocket" -> 2.2; case "grenade" -> 1.6; case "flare" -> 1.8; case "bolt" -> 3.5;
            case "javelin" -> 0.9; case "nuke" -> 1.6; case "blackhole" -> 1.0; case "cluster" -> 1.5; default -> 2.0;
        };
        pr.vel = spreadDir(p, g.spread()).scale(speed);
        if (g.kind().equals("javelin")) {
            Vec3 eye = p.getEyePosition();
            pr.target = blockEnd(level, p, eye, eye.add(dir.scale(g.range())));
            List<EHit> hs = entitiesOn(level, p, eye, pr.target, 1.0);
            if (!hs.isEmpty()) pr.target = hs.get(0).e().position();
            pr.vel = new Vec3(dir.x * 0.4, 1.1, dir.z * 0.4);
            actionbar(p, "Javelin locked on", "red");
        }
        PROJ.add(pr);
    }

    // ------------------------------------------------------------------ projectiles
    private static double gravity(String kind) {
        return switch (kind) {
            case "rocket" -> 0.004; case "grenade", "cluster", "bomblet" -> 0.045; case "flare" -> 0.02; case "bolt" -> 0.025;
            case "nuke" -> 0.02; case "blackhole" -> 0.0; case "meteor" -> 0.03; default -> 0.0;
        };
    }

    private static void tickProjectiles() {
        if (PROJ.isEmpty()) return;
        List<Proj> done = new ArrayList<>();
        for (Proj pr : new ArrayList<>(PROJ)) {
            pr.age++;
            ServerLevel level = pr.level;
            if (pr.age > 400) { done.add(pr); continue; }
            if (pr.kind.equals("javelin")) {
                if (pr.age > 22 && pr.target != null) {
                    Vec3 want = pr.target.add(0, 0.5, 0).subtract(pr.pos).normalize().scale(2.6);
                    pr.vel = pr.vel.scale(0.7).add(want.scale(0.3));
                } else pr.vel = pr.vel.scale(1.04);
            } else {
                pr.vel = pr.vel.add(0, -gravity(pr.kind), 0);
            }
            Vec3 next = pr.pos.add(pr.vel);
            BlockHitResult bh = level.clip(new ClipContext(pr.pos, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, (Entity) null));
            Vec3 stop = bh.getType() == HitResult.Type.MISS ? null : bh.getLocation();
            Entity owner = level.getServer().getPlayerList().getPlayer(pr.owner);
            Entity hitE = null;
            Vec3 segEnd = stop != null ? stop : next;
            for (Entity e : level.getEntities((Entity) null, new AABB(pr.pos, segEnd).inflate(1.0), x -> canHit(x, pr.owner))) {
                Optional<Vec3> h = e.getBoundingBox().inflate(0.4).clip(pr.pos, segEnd);
                if (h.isPresent() && (hitE == null || h.get().distanceTo(pr.pos) < stop.distanceTo(pr.pos))) { hitE = e; stop = h.get(); }
            }
            // trail
            switch (pr.kind) {
                case "rocket", "javelin" -> { part(level, ParticleTypes.FLAME, pr.pos, 2, 0.05, 0.01); part(level, ParticleTypes.LARGE_SMOKE, pr.pos, 2, 0.1, 0.02); }
                case "grenade", "cluster", "bomblet" -> part(level, ParticleTypes.SMOKE, pr.pos, 1, 0.02, 0.0);
                case "flare" -> { part(level, ParticleTypes.FIREWORK, pr.pos, 2, 0.05, 0.02); part(level, ParticleTypes.FLAME, pr.pos, 1, 0.02, 0.0); }
                case "bolt" -> part(level, ParticleTypes.CRIT, pr.pos, 1, 0.0, 0.0);
                case "nuke" -> { part(level, ParticleTypes.FLAME, pr.pos, 4, 0.1, 0.02); part(level, ParticleTypes.CAMPFIRE_COSY_SMOKE, pr.pos, 2, 0.1, 0.01); }
                case "blackhole" -> { part(level, ParticleTypes.PORTAL, pr.pos, 20, 0.3, 0.5); part(level, ParticleTypes.SQUID_INK, pr.pos, 2, 0.1, 0.0); }
                case "meteor" -> { part(level, ParticleTypes.FLAME, pr.pos, 6, 0.3, 0.02); part(level, ParticleTypes.LAVA, pr.pos, 1, 0.2, 0.0); part(level, ParticleTypes.LARGE_SMOKE, pr.pos, 3, 0.3, 0.02); }
                default -> { }
            }
            if (stop != null) {
                done.add(pr);
                impact(pr, level, stop, hitE, owner);
            } else {
                pr.pos = next;
                if (pr.pos.y < level.getMinY() - 20) done.add(pr);
            }
        }
        PROJ.removeAll(done);
    }

    private static void impact(Proj pr, ServerLevel level, Vec3 at, Entity hit, Entity owner) {
        switch (pr.kind) {
            case "rocket", "javelin", "grenade", "bomblet" -> boom(level, owner, at, pr.power);
            case "meteor" -> {
                boom(level, owner, at, pr.power);
                if (BLOCK_DAMAGE) for (int i = 0; i < 6; i++) {
                    BlockPos fp = BlockPos.containing(at.x + level.getRandom().nextInt(7) - 3, at.y + 1, at.z + level.getRandom().nextInt(7) - 3);
                    if (level.getBlockState(fp).isAir()) level.setBlock(fp, Blocks.FIRE.defaultBlockState(), 3);
                }
            }
            case "cluster" -> {
                boom(level, owner, at, 3f);
                RandomSource r = level.getRandom();
                for (int i = 0; i < 12; i++) {
                    Proj b = new Proj();
                    b.level = level; b.pos = at.add(0, 1, 0); b.owner = pr.owner; b.ownerName = pr.ownerName; b.gun = pr.gun;
                    b.kind = "bomblet"; b.power = 2.8f;
                    b.vel = new Vec3((r.nextDouble() - .5) * 1.6, 0.8 + r.nextDouble() * 0.6, (r.nextDouble() - .5) * 1.6);
                    PROJ.add(b);
                }
            }
            case "bolt" -> {
                if (hit != null) damage(level, hit, pr.gun.dmg(), pr.owner, true);
                part(level, ParticleTypes.CRIT, at, 6, 0.1, 0.2);
                at(level, at, "playsound minecraft:entity.arrow.hit master @a ~ ~ ~ 1 1");
            }
            case "flare" -> {
                if (hit != null) { hit.igniteForSeconds(6f); damage(level, hit, pr.gun.dmg(), pr.owner, true); }
                part(level, ParticleTypes.FIREWORK, at, 40, 0.4, 0.15);
                part(level, ParticleTypes.FLAME, at, 20, 0.3, 0.05);
            }
            case "nuke" -> nuke(level, at, owner);
            case "blackhole" -> {
                Hole h = new Hole(); h.level = level; h.pos = at.add(0, 2.5, 0); h.owner = pr.owner;
                HOLES.add(h);
                at(level, at, "playsound minecraft:block.portal.trigger master @a ~ ~ ~ 4 0.5");
                at(level, at, "playsound minecraft:entity.warden.sonic_charge master @a ~ ~ ~ 4 0.5");
            }
            default -> boom(level, owner, at, 2f);
        }
    }

    // ------------------------------------------------------------------ black hole
    private static void tickHoles() {
        if (HOLES.isEmpty()) return;
        List<Hole> done = new ArrayList<>();
        for (Hole h : HOLES) {
            h.age++;
            ServerLevel level = h.level;
            double R = 26;
            part(level, ParticleTypes.REVERSE_PORTAL, h.pos, 40, 1.5, 0.05);
            part(level, ParticleTypes.PORTAL, h.pos, 60, 3.0, 1.2);
            part(level, ParticleTypes.SQUID_INK, h.pos, 6, 0.4, 0.0);
            if (h.age % 4 == 0) {
                for (int i = 0; i < 24; i++) {
                    double a = i * Math.PI / 12 + h.age * 0.15;
                    Vec3 q = h.pos.add(Math.cos(a) * 3.2, Math.sin(a * 2) * 0.3, Math.sin(a) * 3.2);
                    level.sendParticles(ParticleTypes.WITCH, q.x, q.y, q.z, 1, 0, 0, 0, 0);
                }
            }
            for (Entity e : level.getEntities((Entity) null, new AABB(h.pos, h.pos).inflate(R), x -> !(x instanceof ServerPlayer sp && (sp.isCreative() || sp.isSpectator())) && !x.isSpectator())) {
                Vec3 d = h.pos.subtract(e.position().add(0, e.getBbHeight() / 2, 0));
                double len = d.length();
                if (len > R || len < 0.01) continue;
                double pull = 0.12 + (R - len) / R * 0.5;
                push(e, e.getDeltaMovement().scale(0.6).add(d.normalize().scale(pull)));
                if (len < 2.8 && e instanceof LivingEntity && h.age % 8 == 0) damage(level, e, 5f, h.owner, true);
            }
            if (BLOCK_DAMAGE && h.age % 5 == 0) {
                RandomSource r = level.getRandom();
                for (int i = 0; i < 10; i++) {
                    BlockPos bp = BlockPos.containing(h.pos.x + r.nextInt(9) - 4, h.pos.y + r.nextInt(9) - 6, h.pos.z + r.nextInt(9) - 4);
                    if (breakable(level, bp)) level.setBlock(bp, Blocks.AIR.defaultBlockState(), 3);
                }
            }
            if (h.age % 40 == 1) at(level, h.pos, "playsound minecraft:block.beacon.ambient master @a ~ ~ ~ 4 0.5");
            if (h.age > 180) {
                done.add(h);
                Entity owner = level.getServer().getPlayerList().getPlayer(h.owner);
                boom(level, owner, h.pos, 7f);
                part(level, ParticleTypes.EXPLOSION_EMITTER, h.pos, 3, 1.5, 0);
            }
        }
        HOLES.removeAll(done);
    }

    // ------------------------------------------------------------------ nuke
    private static void nuke(ServerLevel level, Vec3 at, Entity owner) {
        MinecraftServer s = level.getServer();
        int R = 24;
        at(level, at, "playsound minecraft:entity.generic.explode master @a ~ ~ ~ 20 0.5");
        at(level, at, "playsound minecraft:entity.lightning_bolt.thunder master @a ~ ~ ~ 20 0.5");
        at(level, at, "playsound minecraft:entity.warden.sonic_boom master @a ~ ~ ~ 20 0.5");
        at(level, at, "effect give @a[distance=..160] minecraft:blindness 2 0 true");
        at(level, at, "effect give @a[distance=..160] minecraft:nausea 8 0 true");
        at(level, at, "title @a[distance=..200] title {\"text\":\"☢\",\"color\":\"yellow\",\"bold\":true}");
        at(level, at, "particle minecraft:explosion_emitter ~ ~ ~ 6 3 6 0 40 force");
        at(level, at, "particle minecraft:flash{color:[1.0,1.0,1.0,1.0]} ~ ~10 ~ 0 0 0 0 5 force");
        // kill zone + shock wave
        for (Entity e : level.getEntities((Entity) null, new AABB(at, at).inflate(90), x -> x instanceof LivingEntity && x.isAlive())) {
            if (e instanceof ServerPlayer sp && (sp.isCreative() || sp.isSpectator())) continue;
            double d = e.position().distanceTo(at);
            if (d > 90) continue;
            float dmg = d < R + 10 ? 1000f : (float) (60 * (1 - (d - R - 10) / (90 - R - 10)) + 4);
            damage(level, e, dmg, owner != null ? owner.getUUID() : null, true);
            e.igniteForSeconds(10f);
            Vec3 away = e.position().subtract(at).normalize();
            push(e, away.scale(Math.max(0.5, 4 - d / 25)).add(0, 1.2, 0));
        }
        // crater, a few layers per tick so the server doesn't freeze
        if (BLOCK_DAMAGE) {
            for (int layer = -R; layer <= R; layer++) {
                final int dy = layer;
                later((dy + R) / 3 + 1, () -> {
                    int rr = (int) Math.sqrt(Math.max(0, R * R - dy * dy));
                    for (int dx = -rr; dx <= rr; dx++) for (int dz = -rr; dz <= rr; dz++) {
                        if (dx * dx + dz * dz > rr * rr) continue;
                        BlockPos bp = BlockPos.containing(at.x + dx, at.y + dy * 0.7, at.z + dz);
                        if (breakable(level, bp)) level.setBlock(bp, Blocks.AIR.defaultBlockState(), 2);
                    }
                });
            }
            later(20, () -> {
                RandomSource r = level.getRandom();
                for (int i = 0; i < 260; i++) {
                    double a = r.nextDouble() * Math.PI * 2, d = R * 0.8 + r.nextDouble() * 30;
                    Vec3 g = ground(level, at.x + Math.cos(a) * d, at.z + Math.sin(a) * d);
                    BlockPos bp = BlockPos.containing(g);
                    BlockPos below = bp.below();
                    if (level.getBlockState(bp).isAir() && !level.getBlockState(below).isAir()) {
                        if (r.nextInt(3) == 0) level.setBlock(below, Blocks.BLACKSTONE.defaultBlockState(), 2);
                        level.setBlock(bp, Blocks.FIRE.defaultBlockState(), 3);
                    }
                }
            });
        }
        // mushroom cloud
        for (int t = 0; t < 30; t++) {
            final int tt = t;
            later(t * 4, () -> {
                double h = Math.min(45, tt * 2.0);
                at(level, at.add(0, h / 2, 0), "particle minecraft:campfire_cosy_smoke ~ ~ ~ 2.5 " + f(h / 3 + 1) + " 2.5 0.02 80 force");
                at(level, at.add(0, h / 2, 0), "particle minecraft:large_smoke ~ ~ ~ 3 " + f(h / 3 + 1) + " 3 0.05 60 force");
                at(level, at.add(0, h, 0), "particle minecraft:explosion_emitter ~ ~ ~ " + f(4 + tt * 0.5) + " 3 " + f(4 + tt * 0.5) + " 0 6 force");
                at(level, at.add(0, h, 0), "particle minecraft:flame ~ ~ ~ " + f(5 + tt * 0.4) + " 2 " + f(5 + tt * 0.4) + " 0.05 120 force");
                at(level, at.add(0, h + 3, 0), "particle minecraft:cloud ~ ~ ~ " + f(8 + tt * 0.6) + " 3 " + f(8 + tt * 0.6) + " 0.02 150 force");
                at(level, at.add(0, 1, 0), "particle minecraft:explosion ~ ~ ~ " + f(10 + tt * 2) + " 1 " + f(10 + tt * 2) + " 0 40 force");
                if (tt % 6 == 0) at(level, at, "playsound minecraft:entity.generic.explode master @a ~ ~ ~ 12 0.4");
            });
        }
        // the actual explosion damage + bits
        for (int i = 0; i < 6; i++) {
            final int k = i;
            later(2 + i * 3, () -> {
                double a = k * Math.PI / 3;
                boom(level, owner, at.add(Math.cos(a) * 10, 0, Math.sin(a) * 10), 8f);
            });
        }
        boom(level, owner, at, 12f);
        if (s != null) run(s, "tellraw @a {\"text\":\"☢ A nuke just went off!\",\"color\":\"yellow\",\"bold\":true}");
    }

    // ------------------------------------------------------------------ designator weapons
    private static void designate(ServerPlayer p, ServerLevel level, Gun g, Vec3 eye, Vec3 dir) {
        Vec3 to = eye.add(dir.scale(g.range()));
        Vec3 t = blockEnd(level, p, eye, to);
        if (t.distanceTo(to) < 0.01) { actionbar(p, "No target: aim at the ground", "red"); AMMO.put(ak(p, g), ammo(p, g) + 1); return; }
        Entity owner = p;
        switch (g.kind()) {
            case "orbital" -> {
                actionbar(p, "ORBITAL STRIKE INBOUND", "aqua");
                at(level, t, "title @a[distance=..60] title {\"text\":\"⚠\",\"color\":\"red\",\"bold\":true}");
                at(level, t, "title @a[distance=..60] subtitle {\"text\":\"ORBITAL STRIKE INBOUND\",\"color\":\"aqua\"}");
                for (int i = 0; i < 15; i++) {
                    final int k = i;
                    later(i * 4, () -> {
                        for (double y = 0; y < 80; y += 2.5) level.sendParticles(ParticleTypes.END_ROD, t.x, t.y + y, t.z, 1, 0.05, 0.3, 0.05, 0);
                        for (int j = 0; j < 16; j++) {
                            double a = j * Math.PI / 8 + k * 0.3;
                            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, t.x + Math.cos(a) * (6 - k * 0.35), t.y + 0.3, t.z + Math.sin(a) * (6 - k * 0.35), 1, 0, 0, 0, 0);
                        }
                        at(level, t, "playsound minecraft:block.note_block.pling master @a ~ ~ ~ 3 " + f(0.6 + k * 0.08));
                    });
                }
                later(62, () -> {
                    at(level, t, "particle minecraft:end_rod ~ ~40 ~ 0.6 40 0.6 0.02 600 force");
                    at(level, t, "particle minecraft:electric_spark ~ ~20 ~ 1.5 20 1.5 0.5 400 force");
                    at(level, t, "playsound minecraft:entity.warden.sonic_boom master @a ~ ~ ~ 10 0.6");
                    at(level, t, "playsound minecraft:block.beacon.deactivate master @a ~ ~ ~ 10 0.5");
                    for (int i = 0; i < 4; i++) at(level, t.add((i - 1.5) * 2, 0, (i % 2) * 2 - 1), "summon minecraft:lightning_bolt ~ ~ ~");
                    boom(level, owner, t, 10f);
                    for (int i = 0; i < 8; i++) {
                        double a = i * Math.PI / 4;
                        boom(level, owner, t.add(Math.cos(a) * 7, 0, Math.sin(a) * 7), 5f);
                    }
                    if (BLOCK_DAMAGE) for (int dx = -7; dx <= 7; dx++) for (int dy = -6; dy <= 3; dy++) for (int dz = -7; dz <= 7; dz++) {
                        if (dx * dx + dy * dy * 1.5 + dz * dz > 49) continue;
                        BlockPos bp = BlockPos.containing(t.x + dx, t.y + dy, t.z + dz);
                        if (breakable(level, bp)) level.setBlock(bp, Blocks.AIR.defaultBlockState(), 2);
                    }
                });
            }
            case "airstrike" -> {
                actionbar(p, "Airstrike called in!", "gold");
                Vec3 flat = new Vec3(dir.x, 0, dir.z);
                Vec3 d = flat.lengthSqr() < 0.01 ? new Vec3(1, 0, 0) : flat.normalize();
                at(level, t, "playsound minecraft:entity.phantom.swoop master @a ~ ~ ~ 8 0.5");
                for (int i = 0; i < 14; i++) {
                    final double off = (i - 6.5) * 4;
                    later(30 + i * 3, () -> {
                        Vec3 gp = ground(level, t.x + d.x * off, t.z + d.z * off);
                        for (double y = 1; y < 25; y += 2) level.sendParticles(ParticleTypes.LARGE_SMOKE, gp.x, gp.y + y, gp.z, 1, 0.1, 0.1, 0.1, 0);
                        boom(level, owner, gp, 4.5f);
                    });
                }
                later(26, () -> at(level, t, "playsound minecraft:entity.ender_dragon.flap master @a ~ ~30 ~ 10 0.5"));
            }
            case "meteor" -> {
                actionbar(p, "Meteor shower incoming!", "red");
                at(level, t, "playsound minecraft:entity.blaze.shoot master @a ~ ~ ~ 4 0.5");
                RandomSource r = level.getRandom();
                for (int i = 0; i < 22; i++) {
                    later(i * 5, () -> {
                        Proj m = new Proj();
                        m.level = level; m.owner = p.getUUID(); m.ownerName = p.getName().getString(); m.gun = g; m.kind = "meteor"; m.power = 3.2f;
                        double tx = t.x + (r.nextDouble() - .5) * 30, tz = t.z + (r.nextDouble() - .5) * 30;
                        m.pos = new Vec3(tx - 18, t.y + 70, tz - 6);
                        m.vel = new Vec3(18, -70, 6).normalize().scale(1.8);
                        PROJ.add(m);
                    });
                }
            }
            default -> { }
        }
    }

    // ------------------------------------------------------------------ tick
    private static void tick(MinecraftServer server) {
        SERVER = server;
        if (!TASKS.isEmpty()) {
            List<Task> due = new ArrayList<>();
            for (Task t : TASKS) if (--t.ticks <= 0) due.add(t);
            TASKS.removeAll(due);
            for (Task t : due) { try { t.r.run(); } catch (Exception ignored) { } }
        }
        try { tickProjectiles(); } catch (Exception ignored) { }
        try { tickHoles(); } catch (Exception ignored) { }

        long now = server.getTickCount();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            St s = ST.get(p.getUUID());
            Gun g = gunOf(p.getMainHandItem());
            if (s != null && s.reloadEnd > 0) {
                Gun rg = GUNS.get(s.reloading);
                if (g == null || !g.id().equals(s.reloading)) { s.reloadEnd = 0; }          // switched weapon = cancel reload
                else if (now >= s.reloadEnd) {
                    s.reloadEnd = 0;
                    if (rg != null) AMMO.put(ak(p, rg), rg.mag());
                    sound((ServerLevel) p.level(), p.position(), "minecraft:block.iron_trapdoor.close", 0.8, 1.8);
                    if (rg != null) hud(p, rg);
                }
            }
            if (g == null) continue;
            if (s == null) s = st(p);
            if (g.auto() && now - s.lastUse <= 5 && now >= s.next && s.reloadEnd == 0) fire(p, g);
            if (g.zoom() && p.isShiftKeyDown() && now % 10 == 0)
                run(server, "effect give " + p.getStringUUID() + " minecraft:slowness 1 6 true");
            if (now - s.hud >= 10) { s.hud = now; hud(p, g); }
        }
    }

    // ------------------------------------------------------------------ commands
    private static final SuggestionProvider<CommandSourceStack> GUN_IDS =
            (ctx, b) -> SharedSuggestionProvider.suggest(GUNS.keySet(), b);
    private static final SuggestionProvider<CommandSourceStack> PLAYERS =
            (ctx, b) -> SharedSuggestionProvider.suggest(ctx.getSource().getServer().getPlayerNames(), b);

    static String giveCommand(String player, Gun g) {
        String lore1 = g.op() ? "OP WEAPON" : (g.auto() ? "Automatic" : "Semi-auto") + "  |  " + g.mag() + " rounds";
        String lore2 = g.kind().equals("hit") ? ("Damage " + (int) g.dmg() + (g.pellets() > 1 ? " x" + g.pellets() : "")) : "Special: " + g.kind();
        return "give " + player + " minecraft:carrot_on_a_stick["
                + "item_model=\"astro:gun/" + g.id() + "_" + MODEL + "\","
                + "custom_name={text:\"" + g.name() + "\",color:\"" + (g.op() ? "light_purple" : "gold") + "\",italic:false,bold:" + g.op() + "},"
                + "lore=[{text:\"" + lore1 + "\",color:\"" + (g.op() ? "dark_purple" : "gray") + "\",italic:false},"
                + "{text:\"" + lore2 + "\",color:\"dark_gray\",italic:false},"
                + "{text:\"Right-click: shoot   Shift+right-click: reload\",color:\"dark_gray\",italic:false}],"
                + "custom_data={astro_gun:\"" + g.id() + "\"},unbreakable={},max_stack_size=1,rarity=\"" + (g.op() ? "epic" : "rare") + "\""
                + (g.op() ? ",enchantment_glint_override=true" : "") + "]";
    }

    private static int give(CommandContext<CommandSourceStack> c, String id, String target) {
        CommandSourceStack src = c.getSource();
        if (!allowed(src)) { src.sendFailure(Component.literal("Only the OWNER / ADMIN (or the console) can give guns.")); return 0; }
        Gun g = GUNS.get(id.toLowerCase(Locale.ROOT));
        if (g == null) { src.sendFailure(Component.literal("Unknown gun: " + id + "  (see /gun list)")); return 0; }
        String name;
        if (target != null) {
            ServerPlayer t = src.getServer().getPlayerList().getPlayerByName(target);
            if (t == null) { src.sendFailure(Component.literal("Player not online: " + target)); return 0; }
            name = t.getName().getString();
        } else {
            ServerPlayer me = src.getPlayer();
            if (me == null) { src.sendFailure(Component.literal("Say who: /gun give <gun> <player>")); return 0; }
            name = me.getName().getString();
        }
        run(src.getServer(), giveCommand(name, g));
        src.sendSuccess(() -> Component.literal("§6🔫 Gave §e" + g.name() + "§6 to " + name), false);
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> c) {
        StringBuilder sb = new StringBuilder("§6🔫 Guns (" + GUNS.size() + "):§r ");
        String last = "";
        for (Gun g : GUNS.values()) {
            String cat = g.op() ? "§dOP" : switch (g.arch()) {
                case "pistol", "revolver" -> "§ePistols"; case "smg" -> "§eSMGs"; case "rifle", "bullpup" -> "§eRifles";
                case "sniper" -> "§eSnipers"; case "shotgun", "dbshotgun" -> "§eShotguns"; case "lmg", "minigun" -> "§eMachine guns";
                default -> "§eSpecial";
            };
            if (!cat.equals(last)) { sb.append("\n").append(cat).append("§7: "); last = cat; }
            sb.append("§f").append(g.id()).append("§7, ");
        }
        sb.append("\n§7/gun give <gun> [player]");
        c.getSource().sendSuccess(() -> Component.literal(sb.toString()), false);
        return 1;
    }

    private static void save() {
        try { Files.createDirectories(CFG.getParent()); Files.writeString(CFG, MODEL + " " + BLOCK_DAMAGE); } catch (Exception ignored) { }
    }

    private static void load() {
        try {
            if (Files.exists(CFG)) {
                String[] a = Files.readString(CFG).trim().split("\\s+");
                MODEL = Math.max(1, Math.min(4, Integer.parseInt(a[0])));
                if (a.length > 1) BLOCK_DAMAGE = Boolean.parseBoolean(a[1]);
            }
        } catch (Exception ignored) { }
        try (InputStream in = AstroGuns.class.getResourceAsStream("/astro_guns.txt")) {
            if (in == null) return;
            BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String line;
            while ((line = r.readLine()) != null) {
                String[] a = line.trim().split("\\|");
                if (a.length < 16) continue;
                try {
                    GUNS.put(a[0], new Gun(a[0], a[1], a[2], Float.parseFloat(a[3]), Integer.parseInt(a[4]), Integer.parseInt(a[5]),
                            Integer.parseInt(a[6]), Float.parseFloat(a[7]), Integer.parseInt(a[8]), Double.parseDouble(a[9]),
                            a[10].equals("1"), a[11], Float.parseFloat(a[12]), a[13].equals("1"), a[14].equals("1"), a[15]));
                } catch (Exception ignored) { }
            }
        } catch (Exception ignored) { }
    }

    static void init() {
        load();
        ServerTickEvents.END_SERVER_TICK.register(AstroGuns::tick);

        UseItemCallback.EVENT.register((player, world, hand) -> {
            if (!(player instanceof ServerPlayer p)) return InteractionResult.PASS;
            Gun g = gunOf(p.getMainHandItem());
            if (g == null) return InteractionResult.PASS;
            if (hand != InteractionHand.MAIN_HAND) return InteractionResult.FAIL;
            St s = st(p);
            long now = p.level().getServer().getTickCount();
            boolean newPress = now - s.lastUse > 5;
            s.lastUse = now;
            if (p.isShiftKeyDown() && !g.zoom()) { startReload(p, g); return InteractionResult.FAIL; }
            if (g.auto() || newPress || g.delay() > 4) fire(p, g);
            return InteractionResult.FAIL;
        });

        CommandRegistrationCallback.EVENT.register((d, registryAccess, environment) -> d.register(
                Commands.literal("gun")
                        .then(Commands.literal("give")
                                .then(Commands.argument("gun", StringArgumentType.word()).suggests(GUN_IDS)
                                        .executes(c -> give(c, StringArgumentType.getString(c, "gun"), null))
                                        .then(Commands.argument("player", StringArgumentType.word()).suggests(PLAYERS)
                                                .executes(c -> give(c, StringArgumentType.getString(c, "gun"), StringArgumentType.getString(c, "player"))))))
                        .then(Commands.literal("list").executes(AstroGuns::list))
                        .then(Commands.literal("reload").executes(c -> {
                            ServerPlayer p = c.getSource().getPlayer();
                            if (p == null) return 0;
                            Gun g = gunOf(p.getMainHandItem());
                            if (g != null) startReload(p, g);
                            return 1;
                        }))
                        .then(Commands.literal("model")
                                .then(Commands.argument("variant", StringArgumentType.word())
                                        .suggests((ctx, b) -> SharedSuggestionProvider.suggest(List.of("1", "2", "3", "4"), b))
                                        .executes(c -> {
                                            if (!allowed(c.getSource())) return 0;
                                            try { MODEL = Math.max(1, Math.min(4, Integer.parseInt(StringArgumentType.getString(c, "variant")))); }
                                            catch (Exception e) { return 0; }
                                            save();
                                            // swap the model of every gun in everyone's hands
                                            for (ServerPlayer p : c.getSource().getServer().getPlayerList().getPlayers()) {
                                                Gun g = gunOf(p.getMainHandItem());
                                                if (g != null) run(c.getSource().getServer(), "item modify entity " + p.getStringUUID()
                                                        + " weapon.mainhand {function:\"minecraft:set_components\",components:{\"minecraft:item_model\":\"astro:gun/" + g.id() + "_" + MODEL + "\"}}");
                                            }
                                            c.getSource().sendSuccess(() -> Component.literal("§6🔫 Gun hold style set to " + MODEL
                                                    + ". Guns in hand were updated; give new ones for the rest."), false);
                                            return 1;
                                        })))
                        .then(Commands.literal("blockdamage")
                                .then(Commands.argument("on_off", StringArgumentType.word())
                                        .suggests((ctx, b) -> SharedSuggestionProvider.suggest(List.of("on", "off"), b))
                                        .executes(c -> {
                                            if (!allowed(c.getSource())) return 0;
                                            BLOCK_DAMAGE = StringArgumentType.getString(c, "on_off").equalsIgnoreCase("on");
                                            save();
                                            c.getSource().sendSuccess(() -> Component.literal("§6🔫 Explosions " + (BLOCK_DAMAGE ? "§cDO" : "§ado NOT") + "§6 break blocks now."), false);
                                            return 1;
                                        })))
                        .executes(AstroGuns::list)));
    }
}
