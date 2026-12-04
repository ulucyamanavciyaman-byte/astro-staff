#!/usr/bin/env python3
"""Astro Guns generator. Run AFTER turk_food.py / turk_restaurant.py / turk_kitchen.py.

Outputs:
  src/main/resources/astro_guns.txt   one gun per line (read by AstroGuns.java)
  build/astro_food_pack.zip           re-written: adds 3D gun models + textures (astro:item/gun/...)
  src/main/resources/astro_pack.txt   new sha1 of the pack

Every gun is a 3D item model built from boxes. The barrel points to +X, the grip hangs down (-Y).
Each gun gets 4 model variants (_1.._4) that only differ in how it's held in first / third person,
so /gun model <1-4> can fix the hold direction in game without rebuilding anything.
"""
import hashlib, json, os, struct, sys, zipfile, zlib, math

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

# ============================================================================ the guns
# id, name, model, dmg, delay(ticks), mag, reload(ticks), spread(deg), pellets, range, auto, sound, extra-model-options
# model = archetype used to build the 3D model. type of shot is decided by the 'kind' option (default hitscan).
G = []
def gun(gid, name, arch, dmg, delay, magsize, reload, spread, pellets, rng, auto, sound, **o):
    G.append(dict(id=gid, name=name, arch=arch, dmg=dmg, delay=delay, mag=magsize, reload=reload, spread=spread,
                  pellets=pellets, range=rng, auto=auto, sound=sound, o=o))

# ---------------- pistols
gun("glock17", "Glock 17", "pistol", 6, 3, 17, 30, 1.2, 1, 60, 0, "pistol", rec="black", L=10)
gun("glock18", "Glock 18C", "pistol", 5, 1, 33, 34, 2.4, 1, 55, 1, "pistol", rec="black", L=10, mag="extended")
gun("m1911", "M1911", "pistol", 8, 4, 7, 30, 1.0, 1, 60, 0, "pistol", rec="steel", furn="wood", L=11)
gun("deagle", "Desert Eagle", "pistol", 13, 7, 7, 36, 1.4, 1, 75, 0, "heavy", rec="chrome", L=13, chunky=1)
gun("deagle_gold", "Golden Desert Eagle", "pistol", 15, 7, 7, 36, 1.2, 1, 80, 0, "heavy", rec="gold", L=13, chunky=1)
gun("m9", "Beretta M9", "pistol", 6, 3, 15, 30, 1.1, 1, 60, 0, "pistol", rec="gunmetal", furn="black", L=11)
gun("usp", "HK USP", "pistol", 7, 3, 12, 30, 1.0, 1, 60, 0, "pistol", rec="black", L=11, suppressor=1)
gun("fiveseven", "FN Five-seveN", "pistol", 6, 3, 20, 30, 1.0, 1, 65, 0, "pistol", rec="tan", furn="black", L=11)
gun("p226", "SIG P226", "pistol", 7, 3, 15, 30, 1.0, 1, 60, 0, "pistol", rec="black", L=11)
gun("makarov", "Makarov PM", "pistol", 5, 3, 8, 28, 1.3, 1, 50, 0, "pistol", rec="gunmetal", furn="darkwood", L=9)
gun("luger", "Luger P08", "pistol", 6, 4, 8, 32, 1.1, 1, 55, 0, "pistol", rec="steel", furn="wood", L=11)
gun("c96", "Mauser C96", "pistol", 7, 4, 10, 40, 1.2, 1, 60, 0, "pistol", rec="steel", furn="wood", L=13, mag="front")
gun("python", "Colt Python", "revolver", 11, 8, 6, 50, 0.8, 1, 70, 0, "heavy", rec="chrome", furn="wood", L=14)
gun("model29", "S&W Model 29", "revolver", 13, 9, 6, 52, 0.8, 1, 75, 0, "heavy", rec="steel", furn="darkwood", L=15)
gun("tec9", "TEC-9", "pistol", 5, 2, 32, 34, 2.6, 1, 45, 1, "smg", rec="black", L=12, mag="front")
# ---------------- SMGs
gun("mp5", "HK MP5", "smg", 5, 2, 30, 36, 2.0, 1, 60, 1, "smg", rec="black", L=20, mag="curved", stock="solid")
gun("mp5sd", "HK MP5SD", "smg", 5, 2, 30, 36, 1.8, 1, 55, 1, "smg", rec="black", L=22, mag="curved", stock="solid", suppressor=1)
gun("uzi", "IMI Uzi", "smg", 5, 2, 32, 34, 2.8, 1, 50, 1, "smg", rec="gunmetal", L=15, mag="grip", stock="folded")
gun("microuzi", "Micro Uzi", "smg", 4, 1, 20, 30, 3.4, 1, 40, 1, "smg", rec="black", L=11, mag="grip", stock="none")
gun("mp7", "HK MP7", "smg", 5, 1, 40, 36, 2.2, 1, 55, 1, "smg", rec="black", L=16, mag="grip", stock="skeleton", scope="dot")
gun("p90", "FN P90", "bullpup", 5, 1, 50, 44, 2.2, 1, 60, 1, "smg", rec="black", furn="black", L=18, mag="top", scope="dot")
gun("vector", "KRISS Vector", "smg", 5, 1, 30, 36, 1.8, 1, 55, 1, "smg", rec="black", L=18, mag="straight", stock="skeleton", scope="holo")
gun("thompson", "Thompson M1928", "smg", 6, 2, 50, 50, 2.6, 1, 55, 1, "smg", rec="steel", furn="wood", L=24, mag="drum", stock="wood")
gun("mac10", "MAC-10", "smg", 4, 1, 32, 30, 3.6, 1, 40, 1, "smg", rec="black", L=11, mag="grip", stock="none")
gun("ump45", "HK UMP45", "smg", 6, 2, 25, 36, 1.9, 1, 60, 1, "smg", rec="black", L=20, mag="straight", stock="skeleton", scope="dot")
gun("ppsh", "PPSh-41", "smg", 5, 1, 71, 56, 3.0, 1, 50, 1, "smg", rec="gunmetal", furn="wood", L=24, mag="drum", stock="wood")
gun("mp40", "MP 40", "smg", 5, 2, 32, 40, 2.4, 1, 55, 1, "smg", rec="black", L=20, mag="straight", stock="folded")
gun("bizon", "PP-19 Bizon", "smg", 5, 2, 64, 50, 2.4, 1, 55, 1, "smg", rec="black", L=20, mag="under", stock="folded")
gun("aks74u", "AKS-74U", "smg", 6, 2, 30, 40, 2.4, 1, 60, 1, "smg", rec="black", furn="wood", L=19, mag="curved", stock="folded")
# ---------------- assault rifles
gun("ak47", "AK-47", "rifle", 7, 2, 30, 44, 1.8, 1, 90, 1, "rifle", rec="gunmetal", furn="wood", L=30, mag="curved", stock="wood")
gun("akm", "AKM", "rifle", 7, 2, 30, 44, 1.7, 1, 90, 1, "rifle", rec="black", furn="darkwood", L=30, mag="curved", stock="wood")
gun("ak74", "AK-74", "rifle", 6, 2, 30, 42, 1.4, 1, 95, 1, "rifle", rec="black", furn="tan", L=30, mag="curved", stock="solid")
gun("ak12", "AK-12", "rifle", 7, 2, 30, 40, 1.2, 1, 100, 1, "rifle", rec="black", L=30, mag="curved", stock="skeleton", scope="dot")
gun("m4a1", "M4A1", "rifle", 6, 2, 30, 38, 1.1, 1, 100, 1, "rifle", rec="black", L=27, mag="straight", stock="skeleton", scope="holo")
gun("m16a4", "M16A4", "rifle", 7, 3, 30, 40, 0.8, 1, 110, 0, "rifle", rec="black", L=32, mag="straight", stock="solid", carry=1)
gun("hk416", "HK416", "rifle", 7, 2, 30, 38, 1.0, 1, 105, 1, "rifle", rec="tan", furn="black", L=28, mag="straight", stock="skeleton", scope="acog")
gun("scarh", "FN SCAR-H", "rifle", 9, 3, 20, 42, 1.1, 1, 110, 1, "rifle", rec="tan", furn="black", L=29, mag="straight", stock="solid", scope="dot")
gun("scarl", "FN SCAR-L", "rifle", 7, 2, 30, 40, 1.1, 1, 100, 1, "rifle", rec="tan", furn="black", L=28, mag="straight", stock="solid", scope="holo")
gun("g36c", "HK G36C", "rifle", 6, 2, 30, 40, 1.3, 1, 95, 1, "rifle", rec="black", L=24, mag="straight", stock="skeleton", carry=1)
gun("aug", "Steyr AUG", "bullpup", 7, 2, 30, 42, 1.0, 1, 105, 1, "rifle", rec="olive", furn="black", L=25, mag="straight", scope="acog")
gun("famas", "FAMAS", "bullpup", 6, 1, 25, 40, 1.4, 1, 95, 1, "rifle", rec="black", L=25, mag="straight", carry=1)
gun("tavor", "IWI Tavor", "bullpup", 7, 2, 30, 40, 1.2, 1, 100, 1, "rifle", rec="olive", L=24, mag="straight", scope="dot")
gun("qbz95", "QBZ-95", "bullpup", 7, 2, 30, 42, 1.3, 1, 100, 1, "rifle", rec="olive", L=25, mag="straight", carry=1)
gun("galil", "IWI Galil", "rifle", 7, 2, 35, 46, 1.6, 1, 90, 1, "rifle", rec="gunmetal", furn="wood", L=29, mag="curved", stock="folded")
gun("an94", "AN-94", "rifle", 7, 2, 30, 44, 0.9, 1, 105, 1, "rifle", rec="black", L=31, mag="curved", stock="solid")
gun("fal", "FN FAL", "rifle", 9, 3, 20, 46, 1.0, 1, 115, 0, "rifle", rec="black", furn="wood", L=33, mag="straight", stock="wood", carry=1)
gun("m14", "M14", "rifle", 9, 4, 20, 46, 0.7, 1, 120, 0, "rifle", rec="steel", furn="wood", L=34, mag="straight", stock="wood")
gun("sks", "SKS", "rifle", 8, 4, 10, 50, 0.7, 1, 110, 0, "rifle", rec="gunmetal", furn="wood", L=33, mag="none", stock="wood")
gun("garand", "M1 Garand", "rifle", 9, 5, 8, 50, 0.6, 1, 120, 0, "rifle", rec="steel", furn="wood", L=35, mag="none", stock="wood")
gun("stg44", "StG 44", "rifle", 7, 2, 30, 48, 1.8, 1, 90, 1, "rifle", rec="gunmetal", furn="wood", L=29, mag="curved", stock="wood")
gun("g3", "HK G3", "rifle", 9, 3, 20, 44, 1.0, 1, 115, 1, "rifle", rec="black", L=32, mag="curved", stock="solid")
gun("acr", "Remington ACR", "rifle", 7, 2, 30, 40, 1.1, 1, 100, 1, "rifle", rec="olive", furn="black", L=28, mag="straight", stock="skeleton", scope="holo")
# ---------------- marksman / sniper
gun("svd", "Dragunov SVD", "sniper", 18, 10, 10, 50, 0.3, 1, 160, 0, "sniper", rec="gunmetal", furn="wood", L=38, mag="straight", stock="thumbhole", scope="long", zoom=1)
gun("m24", "M24 SWS", "sniper", 26, 26, 5, 56, 0.1, 1, 200, 0, "sniper", rec="olive", L=38, mag="none", stock="solid", scope="long", zoom=1, bolt=1)
gun("awm", "AWM", "sniper", 32, 30, 5, 60, 0.05, 1, 220, 0, "sniper", rec="olive", furn="black", L=38, mag="straight", stock="skeleton", scope="long", zoom=1, bolt=1, bipod=1)
gun("barrett", "Barrett M82A1", "sniper", 40, 16, 10, 70, 0.3, 1, 250, 0, "heavy", rec="black", L=42, mag="straight", stock="solid", scope="long", zoom=1, bipod=1, brake=1)
gun("intervention", "CheyTac Intervention", "sniper", 38, 30, 7, 64, 0.05, 1, 260, 0, "sniper", rec="black", L=42, mag="straight", stock="skeleton", scope="long", zoom=1, bolt=1, bipod=1)
gun("kar98k", "Karabiner 98k", "sniper", 24, 26, 5, 56, 0.15, 1, 180, 0, "sniper", rec="steel", furn="wood", L=36, mag="none", stock="wood", scope="long", zoom=1, bolt=1)
gun("mosin", "Mosin-Nagant", "sniper", 24, 28, 5, 60, 0.15, 1, 180, 0, "sniper", rec="gunmetal", furn="darkwood", L=38, mag="none", stock="wood", bolt=1)
gun("enfield", "Lee-Enfield", "sniper", 22, 20, 10, 56, 0.2, 1, 170, 0, "sniper", rec="steel", furn="wood", L=36, mag="straight", stock="wood", bolt=1)
gun("springfield", "M1903 Springfield", "sniper", 23, 26, 5, 56, 0.15, 1, 175, 0, "sniper", rec="steel", furn="wood", L=36, mag="none", stock="wood", scope="long", zoom=1, bolt=1)
gun("vss", "VSS Vintorez", "sniper", 12, 4, 20, 46, 0.6, 1, 120, 1, "smg", rec="black", furn="wood", L=28, mag="straight", stock="thumbhole", scope="acog", zoom=1, suppressor=1)
gun("m110", "M110 SASS", "sniper", 16, 7, 20, 46, 0.3, 1, 170, 0, "sniper", rec="tan", furn="black", L=36, mag="straight", stock="solid", scope="long", zoom=1)
# ---------------- shotguns
gun("r870", "Remington 870", "shotgun", 3, 18, 6, 60, 6.0, 9, 30, 0, "shotgun", rec="black", furn="wood", L=32, stock="wood", pump=1)
gun("spas12", "Franchi SPAS-12", "shotgun", 3, 12, 8, 64, 6.5, 9, 30, 0, "shotgun", rec="black", L=30, stock="folded", pump=1)
gun("aa12", "AA-12", "shotgun", 3, 4, 20, 56, 7.0, 8, 28, 1, "shotgun", rec="black", L=28, mag="drum", stock="solid")
gun("benelli", "Benelli M4", "shotgun", 3, 8, 7, 60, 6.0, 9, 32, 0, "shotgun", rec="black", L=31, stock="solid")
gun("doublebarrel", "Double Barrel", "dbshotgun", 4, 6, 2, 40, 8.0, 10, 26, 0, "shotgun", rec="steel", furn="wood", L=30)
gun("sawedoff", "Sawed-Off Shotgun", "dbshotgun", 4, 5, 2, 36, 11.0, 12, 18, 0, "shotgun", rec="steel", furn="wood", L=17)
gun("saiga12", "Saiga-12", "shotgun", 3, 6, 10, 56, 6.5, 8, 30, 0, "shotgun", rec="black", L=30, mag="straight", stock="folded")
gun("ksg", "Kel-Tec KSG", "bullpup", 3, 14, 14, 70, 6.0, 9, 30, 0, "shotgun", rec="black", L=24, mag="none", pump=1)
gun("m1887", "Winchester 1887", "shotgun", 4, 16, 5, 60, 7.0, 9, 26, 0, "shotgun", rec="steel", furn="wood", L=30, stock="wood", lever=1)
# ---------------- machine guns
gun("m249", "M249 SAW", "lmg", 6, 2, 100, 90, 2.2, 1, 100, 1, "rifle", rec="black", L=34, mag="box", stock="solid", bipod=1, carry=1)
gun("pkm", "PKM", "lmg", 7, 2, 100, 96, 2.2, 1, 100, 1, "heavy", rec="black", furn="wood", L=36, mag="box", stock="thumbhole", bipod=1)
gun("m60", "M60", "lmg", 7, 2, 100, 100, 2.4, 1, 100, 1, "heavy", rec="gunmetal", L=37, mag="box", stock="solid", bipod=1, carry=1)
gun("rpk", "RPK", "lmg", 7, 2, 75, 80, 2.0, 1, 95, 1, "rifle", rec="black", furn="wood", L=34, mag="drum", stock="wood", bipod=1)
gun("mg42", "MG 42", "lmg", 7, 1, 50, 90, 2.8, 1, 95, 1, "heavy", rec="gunmetal", furn="black", L=36, mag="box", stock="solid", bipod=1)
gun("minigun", "M134 Minigun", "minigun", 5, 1, 300, 140, 3.2, 2, 90, 1, "minigun", rec="black", L=34)
gun("browning", "Browning M2", "lmg", 12, 3, 100, 120, 2.0, 1, 130, 1, "heavy", rec="olive", L=40, mag="box", stock="none", bipod=1)
# ---------------- explosives / special real-world
gun("rpg7", "RPG-7", "rpg", 0, 40, 1, 70, 0.5, 1, 160, 0, "rocket", rec="olive", furn="wood", L=34, kind="rocket", power=4)
gun("law", "M72 LAW", "tube", 0, 40, 1, 70, 0.5, 1, 160, 0, "rocket", rec="olive", L=28, kind="rocket", power=3.5)
gun("javelin", "FGM-148 Javelin", "tube", 0, 60, 1, 90, 0.0, 1, 220, 0, "rocket", rec="olive", L=36, kind="javelin", power=6, big=1)
gun("m79", "M79 Grenade Launcher", "launcher", 0, 30, 1, 46, 1.0, 1, 90, 0, "launcher", rec="steel", furn="wood", L=22, kind="grenade", power=2.5)
gun("m32", "Milkor MGL", "launcher", 0, 10, 6, 90, 1.5, 1, 90, 0, "launcher", rec="black", L=24, kind="grenade", power=2.5, revolver=1)
gun("flamethrower", "M2 Flamethrower", "launcher", 2, 1, 200, 80, 9.0, 3, 10, 1, "flame", rec="olive", L=30, kind="flame", tank=1)
gun("crossbow", "Tactical Crossbow", "crossbow", 16, 24, 1, 30, 0.2, 1, 120, 0, "bow", rec="black", L=22, kind="bolt")
gun("taser", "Taser X26", "pistol", 2, 30, 1, 40, 0.5, 1, 12, 0, "zap", rec="yellow", furn="black", L=9, kind="taser")
gun("nailgun", "Nail Gun", "pistol", 3, 2, 50, 40, 2.0, 1, 30, 1, "nail", rec="orange", furn="black", L=11, chunky=1)
gun("flaregun", "Flare Gun", "pistol", 4, 20, 1, 30, 0.5, 1, 80, 0, "launcher", rec="orange", L=10, kind="flare")
# ---------------- OP weapons (still just /gun give)
gun("orbital", "Orbital Strike Designator", "op_designator", 0, 100, 1, 160, 0, 1, 400, 0, "op", rec="white", furn="cyan", L=16, kind="orbital", op=1)
gun("nuke", "Nuke Launcher", "op_nuke", 0, 200, 1, 400, 0, 1, 220, 0, "op", rec="hazard", furn="yellow", L=36, kind="nuke", op=1)
gun("railgun", "Railgun", "op_rail", 80, 30, 5, 80, 0, 1, 300, 0, "rail", rec="gunmetal", furn="cyan", L=36, kind="rail", op=1)
gun("blackhole", "Black Hole Gun", "op_blackhole", 0, 120, 1, 200, 0, 1, 80, 0, "op", rec="black", furn="purple", L=24, kind="blackhole", op=1)
gun("airstrike", "Airstrike Radio", "op_radio", 0, 160, 1, 200, 0, 1, 300, 0, "op", rec="olive", furn="black", L=10, kind="airstrike", op=1)
gun("laserminigun", "Laser Minigun", "minigun", 7, 1, 999, 100, 1.2, 2, 120, 1, "laser", rec="white", furn="red", L=34, kind="laser", op=1)
gun("thunder", "Thunder Rifle", "op_rail", 20, 14, 8, 60, 0, 1, 200, 0, "thunder", rec="gold", furn="cyan", L=32, kind="thunder", op=1)
gun("clusternuke", "Cluster Bomb Launcher", "op_nuke", 0, 120, 1, 200, 0, 1, 160, 0, "op", rec="black", furn="red", L=32, kind="cluster", op=1)
gun("deathray", "Death Ray", "op_rail", 9999, 40, 3, 100, 0, 1, 400, 0, "rail", rec="black", furn="red", L=34, kind="deathray", op=1)
gun("meteor", "Meteor Shower Staff", "op_designator", 0, 160, 1, 200, 0, 1, 300, 0, "op", rec="darkwood", furn="orange", L=18, kind="meteor", op=1)

# ============================================================================ PNG + textures
def png(px):
    h, w = len(px), len(px[0])
    raw = b"".join(b"\x00" + bytes(v for p in row for v in p) for row in px)
    def chunk(t, d): return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xffffffff)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0)) + \
        chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b"")

def h32(*a):
    x = 2166136261
    for v in a:
        x ^= (int(v) & 0xffffffff); x = (x * 16777619) & 0xffffffff
    x ^= x >> 13; x = (x * 1274126177) & 0xffffffff
    return (x & 0xffff) / 65535.0

def c(hexs): return tuple(int(hexs[i:i + 2], 16) for i in (0, 2, 4))
def cl(v): return max(0, min(255, int(v)))

def tex(base, seed, noise=.06, brushed=0, grain=0, stripes=None, glow=0, lens=0):
    b = c(base)
    px = []
    for y in range(16):
        row = []
        for x in range(16):
            f = 1 + (h32(seed, x, y) - .5) * 2 * noise
            if brushed: f *= 1 + (h32(seed, 77, y) - .5) * brushed
            if grain: f *= 1 + math.sin((y + math.sin(x * .6 + seed) * 1.6) * 1.7) * grain
            col = b
            if stripes and ((x + y) // 4) % 2: col = c(stripes)
            if glow:
                d = abs(y - 7.5) / 7.5
                f *= 1.25 - d * .45
            if lens:
                if (x - 5) ** 2 + (y - 5) ** 2 < 6: col = (230, 245, 255)
            if y == 0 or x == 0: f *= 1.12
            if y == 15 or x == 15: f *= .82
            row.append((cl(col[0] * f), cl(col[1] * f), cl(col[2] * f), 255))
        px.append(row)
    return px

TEX = {
    "black": tex("222326", 1, .05), "gunmetal": tex("3d4148", 2, .05, brushed=.12), "grey": tex("6d727a", 3, .05),
    "steel": tex("9ea3ab", 4, .04, brushed=.18), "chrome": tex("d8dbe0", 5, .03, brushed=.25),
    "gold": tex("d4a72c", 6, .05, brushed=.2), "wood": tex("8b5a2f", 7, .05, grain=.13), "darkwood": tex("5a3519", 8, .05, grain=.13),
    "tan": tex("b39a6b", 9, .05), "olive": tex("5b6236", 10, .06), "orange": tex("e0761c", 11, .05), "red": tex("b32a22", 12, .05, glow=1),
    "yellow": tex("f0c22c", 13, .05), "white": tex("e4e6ea", 14, .03), "rubber": tex("17171a", 15, .08),
    "lens": tex("2c5f9a", 16, .02, lens=1), "cyan": tex("2fe4ff", 17, .03, glow=1), "purple": tex("8b3dff", 18, .04, glow=1),
    "hazard": tex("f0c22c", 19, .04, stripes="1b1b1b"), "brass": tex("c9a24a", 20, .05, brushed=.15),
}

# ============================================================================ model building
class M:
    def __init__(s): s.e = []
    def box(s, x0, y0, z0, x1, y1, z1, t, rot=None):
        x0, x1 = sorted((x0, x1)); y0, y1 = sorted((y0, y1)); z0, z1 = sorted((z0, z1))
        if x1 - x0 < .01 or y1 - y0 < .01 or z1 - z0 < .01: return
        def uv(a, b): return [0, 0, round(min(16, max(1, a)), 2), round(min(16, max(1, b)), 2)]
        dx, dy, dz = x1 - x0, y1 - y0, z1 - z0
        faces = {"north": uv(dx, dy), "south": uv(dx, dy), "east": uv(dz, dy), "west": uv(dz, dy), "up": uv(dx, dz), "down": uv(dx, dz)}
        el = {"from": [x0, y0, z0], "to": [x1, y1, z1],
              "faces": {k: {"uv": v, "texture": "#" + t} for k, v in faces.items()}}
        if rot: el["rotation"] = {"angle": rot[0], "axis": rot[1], "origin": rot[2]}
        s.e.append(el)
    # symmetric in z around 8
    def b(s, x0, x1, y0, y1, w, t, rot=None):
        s.box(x0, y0, 8 - w / 2, x1, y1, 8 + w / 2, t, rot)

def build(g):
    o = g["o"]; a = g["arch"]; L = o.get("L", 28)
    rec = o.get("rec", "black"); furn = o.get("furn", rec if rec not in ("tan", "olive", "chrome", "gold", "white", "orange", "yellow", "hazard") else "black")
    m = M()
    mag = o.get("mag", "straight")
    def grip(x, h=4, w=1.6, t=None):
        m.b(x, x + 1.8, 8 - h, 8.2, w, t or furn, (-22.5, "z", [x + .9, 8, 8]))
    def trigger(x):
        m.b(x, x + 2.2, 6.8, 7.1, .6, "black"); m.b(x + .9, x + 1.2, 7.1, 8, .5, "black")
    def magazine(x, kind):
        if kind == "curved":
            m.b(x, x + 1.8, 5.5, 8.1, 1.3, rec if rec != "chrome" else "black", (22.5, "z", [x + .9, 8, 8]))
            m.b(x + 1.0, x + 2.8, 3.2, 5.8, 1.3, rec if rec != "chrome" else "black", (-22.5 if False else 22.5, "z", [x + 1.9, 5.8, 8]))
        elif kind in ("straight", "extended", "front"):
            ln = 5 if kind == "extended" else 3.6
            m.b(x, x + 1.8, 8.1 - ln, 8.1, 1.3, "black")
            m.b(x - .1, x + 1.9, 8 - ln - .4, 8.1 - ln, 1.5, "black")
        elif kind == "drum":
            m.b(x - 1, x + 3.2, 3.4, 7.8, 3.2, "black"); m.b(x - .4, x + 2.6, 4, 7.2, 3.6, "gunmetal")
        elif kind == "box":
            m.b(x - 1, x + 3.4, 4, 7.8, 3.4, "olive" if rec != "olive" else "black")
        elif kind == "under":
            m.b(x, x + 9, 6.2, 7.8, 2.6, "black")
        elif kind == "top":
            m.b(x, x + 9, 11, 12.2, 1.8, "black")
    def stock(x_end, kind, y0=7.6, y1=10.4):
        if kind == "solid": m.b(x_end - 7, x_end, y0, y1, 1.6, furn if furn != rec else "black"); m.b(x_end - 7.6, x_end - 7, y0 - .4, y1 + .2, 1.8, "rubber")
        elif kind == "wood": m.b(x_end - 8, x_end, y0 - .6, y1 - .4, 1.8, furn, (-12 if False else 0, "z", [x_end, 9, 8]) if False else None); m.b(x_end - 8, x_end - 5, y0 - 1.6, y0 - .6, 1.8, furn)
        elif kind == "skeleton": m.b(x_end - 7, x_end, y1 - .8, y1, 1, "black"); m.b(x_end - 7, x_end, y0, y0 + .8, 1, "black"); m.b(x_end - 7.8, x_end - 7, y0, y1, 1.4, "rubber")
        elif kind == "thumbhole": m.b(x_end - 8, x_end, y1 - 1, y1, 1.6, furn); m.b(x_end - 8, x_end - 2, y0 - .8, y0 + .6, 1.6, furn); m.b(x_end - 8, x_end - 7, y0 - .8, y1, 1.6, furn)
        elif kind == "folded": m.b(x_end - 1, x_end + 8, 7.0, 7.6, .8, "black")
    def scope(x0, kind, y=11):
        if kind == "dot": m.b(x0, x0 + 2.5, y, y + 1.6, 1.4, "black"); m.b(x0 + .3, x0 + 2.2, y + .4, y + 1.4, 1.5, "lens")
        elif kind == "holo": m.b(x0, x0 + 3, y, y + .6, 1.6, "black"); m.b(x0, x0 + .5, y + .6, y + 2.2, 1.6, "black"); m.b(x0 + 2.5, x0 + 3, y + .6, y + 2.2, 1.6, "black"); m.b(x0 + .5, x0 + 2.5, y + 2, y + 2.2, 1.6, "black")
        elif kind == "acog": m.b(x0, x0 + 4, y + .3, y + 2, 1.8, rec if rec in ("tan", "olive") else "black"); m.b(x0 + 3.9, x0 + 4.1, y + .5, y + 1.8, 1.6, "lens")
        elif kind == "long":
            m.b(x0, x0 + 9, y + .6, y + 2.0, 1.4, "black"); m.b(x0 - 1.5, x0, y + .3, y + 2.3, 1.9, "black"); m.b(x0 + 9, x0 + 11, y + .2, y + 2.4, 2.1, "black")
            m.b(x0 + 10.9, x0 + 11.05, y + .4, y + 2.2, 1.9, "lens"); m.b(x0 + 2, x0 + 3, y - .4, y + .6, 1, "black"); m.b(x0 + 6, x0 + 7, y - .4, y + .6, 1, "black")
    def muzzle(x, y=9.3, w=.9, sup=False, brake=False):
        if sup: m.b(x, x + 6, y - .9, y + .9, 1.8, "black")
        elif brake: m.b(x, x + 2.4, y - .9, y + .9, 2.2, "black"); m.b(x + .6, x + 1.8, y - 1, y + 1, 2.4, "gunmetal")
        else: m.b(x, x + .8, y - .6, y + .6, w + .4, "black")

    if a in ("pistol", "revolver"):
        x0 = 0; ch = o.get("chunky", 0)
        if a == "pistol":
            m.b(x0, L, 9, 11 + ch * .4, 1.6 + ch * .4, rec)                       # slide
            m.b(x0 + .4, L - 1, 8, 9, 1.5, furn if furn != rec else rec)         # frame
            for i in range(4): m.b(x0 + .8 + i * .6, x0 + 1.1 + i * .6, 9.6, 10.6, 1.7 + ch * .4, "black")  # serrations
            m.b(L - .6, L - .2, 11 + ch * .4, 11.6 + ch * .4, .4, "black"); m.b(x0 + .3, x0 + .9, 11 + ch * .4, 11.6 + ch * .4, .8, "black")
            muzzle(L, 10, .8, o.get("suppressor"))
            grip(x0 + .4, 4.6, 1.6)
            if o.get("mag") == "front": magazine(x0 + 4.5, "straight")
            elif o.get("mag") == "extended": m.b(x0 - .5, x0 + 1.3, 1.2, 3.6, 1.3, "black")
            trigger(x0 + 2.8)
            if o.get("kind") == "taser": m.b(L - 1, L + .5, 8.8, 11, 1.8, "black")
        else:
            m.b(x0, x0 + 6, 8, 10.6, 1.6, rec)                       # frame
            m.b(x0 + 2.4, x0 + 5.6, 7.6, 10.8, 2.6, rec)              # cylinder
            m.b(x0 + 2.8, x0 + 5.2, 7.3, 11.1, 2.0, rec)
            m.b(x0 + 6, L, 9.2, 10.6, 1.2, rec); m.b(x0 + 6, L, 8.6, 9.2, .9, rec)  # barrel + ejector
            m.b(L - .8, L - .4, 10.6, 11.2, .4, "black"); m.b(x0 - .4, x0 + .6, 10.2, 11.4, .6, rec)   # sights / hammer
            grip(x0 - .2, 4.4, 1.8)
            trigger(x0 + 2.4)
    elif a in ("smg", "rifle", "lmg", "sniper", "shotgun"):
        sk = o.get("stock", "none")
        st = 0 if sk in ("none", "folded") else 7
        rl = {"smg": 8, "rifle": 10, "lmg": 12, "sniper": 9, "shotgun": 9}[a]
        r0, r1 = st, st + rl
        hg = {"smg": 3, "rifle": 7, "lmg": 8, "sniper": 9, "shotgun": 9}[a]
        bar0 = r1 + hg
        if bar0 >= L - 1: bar0 = L - 2
        m.b(r0, r1, 8, 11, 2.0, rec)                                   # receiver
        m.b(r0 + .5, r1 - .5, 11, 11.4, 1.6, "black")                  # top rail
        m.b(r1, bar0, 8.2, 10.8, 2.3 if a != "sniper" else 1.9, furn if a in ("rifle", "smg") and furn in ("wood", "darkwood", "tan") else (rec if a != "lmg" else "black"))   # handguard
        bw = 1.3 if a == "lmg" else (1.0 if a != "shotgun" else 1.3)
        m.b(bar0, L, 9.4 - bw / 2 + .2, 9.4 + bw / 2 + .2, bw, "black" if rec not in ("steel", "chrome") else "steel")  # barrel
        if a == "shotgun":
            m.b(r1, L - 2, 7.6, 8.8, 1.2, "black")                         # tube
            if o.get("pump"): m.b(r1 + 3, r1 + 8, 7.2, 9.4, 2.2, furn if furn in ("wood", "darkwood") else "black")
            if o.get("lever"): m.b(r0 + 2, r0 + 6, 6.2, 6.8, .8, rec)
        m.b(L - 1.2, L - .8, 10.5, 11.5, .4, "black")                  # front sight
        muzzle(L, 9.6, bw, o.get("suppressor"), o.get("brake"))
        grip(r0 + rl * .3, 4.2 if a != "sniper" else 3.6)
        trigger(r0 + rl * .3 + 1.8)
        if sk != "none": stock(st if sk != "folded" else r0 + .5, sk)
        if a == "sniper" and sk in ("wood",): m.b(0, st, 6.8, 7.6, 1.8, furn)
        mk = mag
        if a == "shotgun" and mk == "straight" and g["id"] not in ("saiga12",): mk = "none"
        if mk == "grip": magazine(r0 + rl * .3 - .1, "straight"); m.b(r0 + rl * .3 - .3, r0 + rl * .3 + 2.1, 3.0, 3.6, 1.7, "black")
        elif mk != "none" and mk != "top" and mk != "under": magazine(r0 + rl * .62, mk)
        elif mk == "under": magazine(r1 - 2, "under")
        if o.get("carry"): m.b(r0 + 1.5, r1 - 1, 12, 12.8, .8, rec); m.b(r0 + 1.5, r0 + 2.2, 11.2, 12.8, .8, rec); m.b(r1 - 1.7, r1 - 1, 11.2, 12.8, .8, rec)
        if o.get("bipod"): m.b(bar0 - 1, bar0 - .2, 4.5, 8.4, 2.6, "black", (22.5, "z", [bar0 - .6, 8.4, 8]))
        if o.get("bolt"): m.b(r0 + rl - 2.5, r0 + rl - 2, 9.5, 10, 3.8, rec); m.b(r0 + rl - 2.8, r0 + rl - 1.6, 9.3, 10.2, 1, "black")
        sc = o.get("scope", "none")
        if sc != "none": scope(r0 + (1 if sc == "long" else rl * .35), sc, 11.4)
    elif a == "bullpup":
        m.b(0, L - 6, 7.6, 11, 2.4, rec)                            # body
        m.b(0, 1, 7.2, 11.2, 2.6, "rubber")                          # butt pad
        m.b(L - 6, L, 9.0, 10.0, 1.0, "black")                       # barrel
        m.b(L - 9, L - 5, 8, 10.6, 2.3, furn)
        muzzle(L, 9.5, 1.0)
        grip(L - 13, 4.2); trigger(L - 11.3)
        m.b(L - 13.6, L - 10.6, 5.4, 7.6, 2.4, furn)                  # trigger guard / foregrip
        if mag == "top": magazine(3, "top")
        elif mag != "none": magazine(4, "straight")
        if g["id"] == "ksg": m.b(5, L - 6, 7.0, 8.2, 2.6, "black")
        if o.get("carry"): m.b(4, L - 8, 11.6, 12.6, .9, rec); m.b(4, 5, 11, 12.6, .9, rec); m.b(L - 9, L - 8, 11, 12.6, .9, rec)
        sc = o.get("scope", "none")
        if sc != "none": scope(7, sc, 11)
    elif a == "dbshotgun":
        st = 8 if L > 20 else 4
        m.b(0, st, 6.6, 9.8, 1.8, furn)
        m.b(st, st + 4, 8, 10.6, 2.2, rec)
        for z in (7.3, 8.7): m.box(st + 4, 9.6, z - .65, L, 11.0, z + .65, "black" if rec != "steel" else "steel")
        m.b(st + 4, st + 12 if L > 20 else L - 2, 8.2, 9.6, 2.2, furn)
        grip(st - .5, 3.4); trigger(st + .8)
    elif a == "minigun":
        m.b(0, 9, 7, 12, 4, rec)                      # motor housing
        m.b(9, 11, 7.2, 11.8, 4.2, "black")
        for i in range(6):
            ang = i * math.pi / 3
            zz = 8 + math.cos(ang) * 1.3; yy = 9.5 + math.sin(ang) * 1.3
            m.box(11, yy - .4, zz - .4, L, yy + .4, zz + .4, "black" if o.get("kind") != "laser" else "red")
        m.b(L - 8, L - 7, 7.8, 11.2, 3.6, rec); m.b(L - 1, L, 7.8, 11.2, 3.6, rec)
        m.b(3, 7, 12, 13.6, 1, "black"); m.b(3, 3.8, 12, 13.6, 1, "black")          # carry handle
        grip(2, 4); m.b(-4, 0, 6, 10, 4, "olive" if rec != "white" else "white")   # ammo box
        if o.get("kind") == "laser": m.b(1, 8, 12, 12.6, 4.2, "red")
    elif a in ("rpg", "tube"):
        big = o.get("big")
        r = 2.4 if a == "rpg" else (3.2 if big else 2.2)
        m.b(0, L - (6 if a == "rpg" else 0), 9 - r / 2 + .5, 9 + r / 2 + .5, r, rec)
        if a == "rpg":
            m.b(8, 14, 9 - r / 2 + .3, 9 + r / 2 + .7, r + .4, furn)
            m.b(L - 6, L - 4, 8.2, 11.8, 3.2, "olive"); m.b(L - 4, L - 1.4, 8.7, 11.3, 2.4, "olive"); m.b(L - 1.4, L, 9.4, 10.6, 1.2, "olive")
            m.b(-1, 0, 8.6, 11.4, 2.8, "black")
        else:
            m.b(-.6, 0, 9 - r / 2, 9 + r / 2 + 1, r + .4, "black"); m.b(L, L + .6, 9 - r / 2, 9 + r / 2 + 1, r + .4, "black")
            m.b(L * .35, L * .35 + (5 if big else 3), 9 + r / 2 + .5, 9 + r / 2 + 2.5, 2.4 if big else 1.4, "black")
            if big: m.b(L * .35, L * .35 + 5, 9 + r / 2 + .7, 9 + r / 2 + 2.3, 2.5, "lens")
        grip(L * .4, 3.6); trigger(L * .4 + 1.6); m.b(L * .6, L * .6 + 1.8, 5.6, 8.2, 1.6, "black")
    elif a == "launcher":
        if o.get("tank"):
            m.b(0, L - 6, 8.6, 10.4, 1.8, rec); m.b(L - 6, L, 8.8, 10.2, 1.4, "black"); m.b(L - 1, L, 8.4, 10.6, 2.2, "orange")
            m.b(2, 10, 4.6, 8.6, 3.0, "olive"); m.b(2.5, 9.5, 4.2, 4.6, 2.6, "black")
            grip(10, 4); trigger(11.6); m.b(16, 17.8, 5.4, 8.6, 1.6, "black")
        elif o.get("revolver"):
            m.b(0, 6, 7.6, 10.6, 1.6, "black"); m.b(6, 12, 6.6, 11.8, 4.8, rec); m.b(12, L, 8.6, 11.2, 2.6, rec)
            grip(4, 4); trigger(6)
        else:
            m.b(0, 9, 7.2, 10.2, 2.2, furn); m.b(9, 13, 8.2, 11.2, 2.6, rec); m.b(13, L, 8.6, 11.6, 3.0, rec)
            m.b(L - .4, L, 8.4, 11.8, 3.2, "black"); grip(8.5, 3.4); trigger(10)
    elif a == "crossbow":
        m.b(0, 7, 7.6, 10, 1.6, "black"); m.b(7, L, 9.2, 10.2, 1.6, rec)
        m.box(L - 4, 9.4, 2, L - 3, 10.0, 14, "black")                   # limbs
        m.box(L - 6.5, 9.6, 2.2, L - 3.5, 9.8, 2.6, "white"); m.box(L - 6.5, 9.6, 13.4, L - 3.5, 9.8, 13.8, "white")
        m.b(9, 13, 10.6, 12, 1.4, "black"); grip(7, 4); trigger(8.6)
    elif a == "op_designator":
        m.b(0, L - 4, 7, 11, 3, rec); m.b(L - 4, L, 7.6, 10.4, 2.4, "black"); m.b(L - .2, L, 8, 10, 2, "lens")
        m.b(1, L - 5, 11, 11.4, 2.6, furn); m.b(2, 3, 11, 15, .5, "black"); m.b(2.2, 2.8, 15, 15.6, .7, furn)
        m.b(4, 10, 6.8, 7, 3.1, furn); grip(3, 4.2, 2.0, "black"); trigger(4.6)
        if o.get("kind") == "meteor":
            m.e.clear(); m.b(0, L - 3, 8.6, 10, 1.4, rec); m.b(L - 3, L, 7.8, 10.8, 3, furn); m.b(L - 2.4, L - .6, 7.2, 11.4, 1.6, "yellow")
    elif a == "op_nuke":
        m.b(0, L, 8, 13, 5, rec)                                  # fat tube
        m.b(-1, 0, 7.6, 13.4, 5.4, "black"); m.b(L, L + 1, 7.6, 13.4, 5.4, "black")
        m.b(L + 1, L + 4, 8.6, 12.4, 3.8, furn); m.b(L + 4, L + 6, 9.4, 11.6, 2.2, furn); m.b(L + 6, L + 7, 10, 11, 1, "black")   # warhead
        for x in (4, 12, 20): m.b(x, x + 1, 13, 13.4, 5.2, "black")
        m.b(10, 16, 13.4, 15, 2.2, "black"); m.b(15.8, 16, 13.6, 14.8, 2, "lens")
        grip(12, 4.4, 2, "black"); trigger(13.6); m.b(20, 22, 4.6, 8, 2, "black")
    elif a == "op_rail":
        m.b(0, 8, 7.4, 10.6, 2.4, rec); m.b(8, 16, 7.6, 11.4, 3.2, rec)
        m.b(16, L, 8.2, 8.8, 2.2, rec); m.b(16, L, 10.6, 11.2, 2.2, rec)       # two rails
        m.b(16, L - 1, 9.3, 10.1, .8, furn)                                    # energy between
        for x in range(17, int(L) - 1, 3): m.b(x, x + .6, 8.0, 11.4, 2.6, furn)
        m.b(9, 15, 11.4, 12.2, 1.4, furn); scope(9, "long" if o.get("kind") != "thunder" else "dot", 12.2)
        grip(6, 4.2, 1.8, "black"); trigger(7.6); m.b(0, 1, 7, 11, 2.6, "rubber")
    elif a == "op_blackhole":
        m.b(0, 8, 7.6, 10.4, 2.2, rec); m.b(8, 16, 7, 12, 4, rec)
        m.b(9, 15, 7.6, 11.4, 4.4, furn); m.b(10.2, 13.8, 8, 11, 4.8, "black")
        m.b(16, L, 8.6, 10.6, 2, rec); m.b(L - 2, L, 8, 11.2, 3.2, furn); grip(5, 4.2); trigger(6.6)
    elif a == "op_radio":
        m.b(0, L, 4, 13, 3.4, rec); m.b(1, L - 1, 9, 12, 3.5, "black"); m.b(2, 5, 9.6, 11.4, 3.6, "lens")
        m.b(L - 2.4, L - 1.6, 13, 20, .8, "black"); m.b(6, 8, 5, 7, 3.5, furn); m.b(1, 3, 5, 6, 3.5, "red")
    return m.e

# ---- held-pose variants (see /gun model)
def displays(L, op_big=False):
    s_fp = round(min(0.75, 13.0 / L), 3); s_tp = round(min(0.85, 12.0 / L), 3)
    s_gui = round(min(1.0, 15.0 / max(L, 1)), 3)
    base = {
        "gui": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [s_gui] * 3},
        "ground": {"rotation": [0, 0, 0], "translation": [0, 2, 0], "scale": [s_gui * .5] * 3},
        "fixed": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [s_gui] * 3},
        "head": {"rotation": [0, 0, 0], "translation": [0, 6, 0], "scale": [s_gui] * 3},
    }
    out = {}
    for v, (fy, ty) in enumerate([(-90, -90), (-90, 90), (90, -90), (90, 90)], 1):
        d = dict(base)
        d["firstperson_righthand"] = {"rotation": [0, fy, 0], "translation": [1.13, 3.2, 1.13], "scale": [s_fp] * 3}
        d["firstperson_lefthand"] = {"rotation": [0, -fy, 0], "translation": [1.13, 3.2, 1.13], "scale": [s_fp] * 3}
        d["thirdperson_righthand"] = {"rotation": [0, ty, 90], "translation": [0, 3, 1], "scale": [s_tp] * 3}
        d["thirdperson_lefthand"] = {"rotation": [0, -ty, -90], "translation": [0, 3, 1], "scale": [s_tp] * 3}
        out[v] = d
    return out

def model_json(g):
    els = build(g)
    xs = [p for e in els for p in (e["from"][0], e["to"][0])]
    ys = [p for e in els for p in (e["from"][1], e["to"][1])]
    xmin, xmax = min(xs), max(xs); ymin, ymax = min(ys), max(ys)
    dx = 8 - (xmin + xmax) / 2; dy = 8 - (ymin + ymax) / 2
    for e in els:                                       # center the gun on (8, 8)
        e["from"][0] += dx; e["to"][0] += dx; e["from"][1] += dy; e["to"][1] += dy
        if "rotation" in e: e["rotation"]["origin"][0] += dx; e["rotation"]["origin"][1] += dy
        for k in ("from", "to"): e[k] = [round(max(-16, min(32, v)), 3) for v in e[k]]
        if "rotation" in e: e["rotation"]["origin"] = [round(v, 3) for v in e["rotation"]["origin"]]
    used = sorted({f["texture"][1:] for e in els for f in e["faces"].values()})
    textures = {t: f"astro:item/gun/{t}" for t in used}
    textures["particle"] = textures[used[0]]
    return els, textures, xmax - xmin

def main():
    lines = []
    for g in G:
        o = g["o"]
        lines.append("|".join(str(x) for x in [g["id"], g["name"], o.get("kind", "hit"), g["dmg"], g["delay"], g["mag"], g["reload"],
                                                 g["spread"], g["pellets"], g["range"], g["auto"], g["sound"], o.get("power", 0),
                                                 o.get("zoom", 0), o.get("op", 0), g["arch"]]))
    res = os.path.join(ROOT, "src", "main", "resources")
    os.makedirs(res, exist_ok=True)
    open(os.path.join(res, "astro_guns.txt"), "w", encoding="utf-8").write("\n".join(lines) + "\n")

    pack = os.path.join(ROOT, "build", "astro_food_pack.zip")
    old = {}
    if os.path.exists(pack):
        with zipfile.ZipFile(pack) as z:
            for n in z.namelist(): old[n] = z.read(n)
    else:
        os.makedirs(os.path.dirname(pack), exist_ok=True)
        old["pack.mcmeta"] = json.dumps({"pack": {"description": "Astro SMP", "pack_format": 69, "min_format": 69, "max_format": 9999}}).encode()
    for t, px in TEX.items():
        old[f"assets/astro/textures/item/gun/{t}.png"] = png(px)
    for g in G:
        els, textures, L = model_json(g)
        ds = displays(max(L, 8))
        gid = g["id"]
        old[f"assets/astro/models/item/gun/{gid}.json"] = json.dumps(
            {"textures": textures, "elements": els, "display": ds[1]}, separators=(",", ":")).encode()
        for v in (1, 2, 3, 4):
            mid = f"astro:item/gun/{gid}" if v == 1 else f"astro:item/gun/{gid}_{v}"
            if v != 1:
                old[f"assets/astro/models/item/gun/{gid}_{v}.json"] = json.dumps(
                    {"parent": f"astro:item/gun/{gid}", "display": ds[v]}, separators=(",", ":")).encode()
            old[f"assets/astro/items/gun/{gid}_{v}.json"] = json.dumps({"model": {"type": "minecraft:model", "model": mid}}).encode()
    with zipfile.ZipFile(pack, "w", zipfile.ZIP_DEFLATED) as z:
        for n, d in old.items(): z.writestr(n, d)
    run = os.environ.get("GITHUB_RUN_NUMBER", "dev")
    repo = os.environ.get("GITHUB_REPOSITORY", "ulucyamanavciyaman-byte/astro-staff")
    sha1 = hashlib.sha1(open(pack, "rb").read()).hexdigest()
    open(os.path.join(res, "astro_pack.txt"), "w").write(
        f"https://github.com/{repo}/releases/download/build-{run}/astro_food_pack.zip {sha1}\n")
    print(f"guns: {len(G)} ({sum(1 for g in G if g['o'].get('op'))} OP), pack {os.path.getsize(pack)//1024} KB")

if __name__ == "__main__":
    main()
