package modularis.type;

import arc.*;
import arc.graphics.*;
import arc.graphics.g2d.*;
import arc.math.*;
import arc.math.geom.*;
import arc.struct.*;
import arc.util.*;
import arc.util.noise.*;
import mindustry.content.*;
import mindustry.core.*;
import mindustry.game.*;
import mindustry.game.EventType.*;
import mindustry.gen.*;
import mindustry.graphics.*;
import mindustry.world.*;
import mindustry.world.blocks.environment.*;
import mindustry.ui.dialogs.*;

import java.lang.reflect.*;
import java.util.*;

import static mindustry.Vars.*;

public class Snowfall{
    public static final String setting = "mdl-snow";
    // ?
    public static boolean anySeason = false;

    static final int chunk = 16;
    static final float[] layers = {
        Layer.floor + 0.5f, Layer.floor + 0.51f, Layer.floor + 0.52f, Layer.floor + 0.55f, Layer.floor + 0.6f,
        Layer.block - 0.05f, Layer.blockProp + 0.01f
    };
    static final int ground = 0, rimLayer = 1, waterLayer = 2, shoreLayer = 3, oreLayer = 4, wallLayer = 5, rockLayer = 6;

    private static @Nullable WeatherState fall;
    private static @Nullable Method edge;
    private static boolean edgeTried;
    private static TextureRegion[] kinds, rims;
    private static @Nullable Chunk[] chunks;
    private static @Nullable Tiles cachedFor;
    private static int cw, ch;
    private static @Nullable TextureRegion cover;
    private static final TextureRegion piece = new TextureRegion();

    static class Chunk{
        boolean dirty = true;
        @SuppressWarnings("unchecked")
        final ObjectMap<Texture, FloatSeq>[] parts = new ObjectMap[layers.length];

        Chunk(){
            for(int i = 0; i < parts.length; i++) parts[i] = new ObjectMap<>();
        }
    }

    public static boolean winter(){
        int month = Calendar.getInstance().get(Calendar.MONTH);
        return anySeason || month == Calendar.DECEMBER || month == Calendar.JANUARY || month == Calendar.FEBRUARY;
    }

    public static boolean active(){
        return winter() && Core.settings.getBool(setting, true) && state.isGame();
    }

    public static void load(){
        if(headless) return;
        Core.settings.defaults(setting, true);
        ui.settings.addCategory("Modularis", Icon.settings, t -> {
            if(!winter()) return;
            t.pref(new SettingsMenuDialog.SettingsTable.CheckSetting(setting, true, null){{ title = "Snowfall"; }});
            t.pref(new SettingsMenuDialog.SettingsTable.CheckSetting(Aquilo.setting, false, null){{ title = "Aquilo mode"; }});
            t.getChildren().peek().visible(() -> Core.settings.getBool(setting, true));
        });
        Events.run(Trigger.draw, Snowfall::draw);
        Aquilo.load();
        Events.on(WorldLoadEvent.class, e -> chunks = null);
        Events.on(TileChangeEvent.class, e -> touch(e.tile));
    }

    static void refresh(){
        if(chunks == null) return;
        for(Chunk c : chunks) c.dirty = true;
    }

    static void touch(Tile tile){
        if(chunks == null || cachedFor != world.tiles) return;
        int cx = tile.x / chunk, cy = tile.y / chunk;
        for(int x = cx - 1; x <= cx + 1; x++){
            for(int y = cy - 1; y <= cy + 1; y++){
                if(x >= 0 && y >= 0 && x < cw && y < ch) chunks[x + y * cw].dirty = true;
            }
        }
    }

    private static void draw(){
        if(Aquilo.on()) frost();
        if(!active()) return;

        if(kinds == null) collect();
        if(kinds.length == 0) return;
        if(chunks == null || cachedFor != world.tiles){
            cachedFor = world.tiles;
            cw = Mathf.ceil(world.width() / (float)chunk);
            ch = Mathf.ceil(world.height() / (float)chunk);
            chunks = new Chunk[cw * ch];
            for(int i = 0; i < chunks.length; i++) chunks[i] = new Chunk();
        }

        float pad = tilesize * 4f;
        int x0 = Math.max(World.toTile(Core.camera.position.x - Core.camera.width / 2f - pad) / chunk, 0);
        int y0 = Math.max(World.toTile(Core.camera.position.y - Core.camera.height / 2f - pad) / chunk, 0);
        int x1 = Math.min(World.toTile(Core.camera.position.x + Core.camera.width / 2f + pad) / chunk, cw - 1);
        int y1 = Math.min(World.toTile(Core.camera.position.y + Core.camera.height / 2f + pad) / chunk, ch - 1);

        for(int i = 0; i < layers.length; i++){
            Draw.z(layers[i]);
            for(int cx = x0; cx <= x1; cx++){
                for(int cy = y0; cy <= y1; cy++){
                    Chunk c = chunks[cx + cy * cw];
                    if(c.dirty) build(c, cx, cy);
                    for(ObjectMap.Entry<Texture, FloatSeq> e : c.parts[i]){
                        if(e.value.size > 0) Draw.vert(e.key, e.value.items, 0, e.value.size);
                    }
                }
            }
        }
        Draw.reset();

        if(fall == null){
            fall = WeatherState.create();
            fall.init(Weathers.snow);
            fall.windVector.set(1f, 0f).setAngle(250f);
        }
        fall.intensity = 0.5f;
        fall.opacity = 1f;
        fall.draw();
    }

    private static void frost(){
        float pad = tilesize * 4f;
        float l = Core.camera.position.x - Core.camera.width / 2f - pad, r = Core.camera.position.x + Core.camera.width / 2f + pad;
        float b = Core.camera.position.y - Core.camera.height / 2f - pad, t = Core.camera.position.y + Core.camera.height / 2f + pad;
        Draw.z(Layer.block + 0.5f);
        int x0 = Math.max(World.toTile(l), 0), x1 = Math.min(World.toTile(r), world.width() - 1);
        int y0 = Math.max(World.toTile(b), 0), y1 = Math.min(World.toTile(t), world.height() - 1);
        for(int x = x0; x <= x1; x++){
            for(int y = y0; y <= y1; y++){
                Tile tile = world.rawTile(x, y);
                if(tile.build != null && tile.isCenter() && Aquilo.frozen(tile.build)) cap(tile.build);
            }
        }
        Draw.reset();
    }

    private static void build(Chunk c, int cx, int cy){
        c.dirty = false;
        for(ObjectMap<Texture, FloatSeq> m : c.parts){
            for(FloatSeq s : m.values()) s.clear();
        }

        TextureRegion[] walls = Blocks.snowWall.variantRegions(), ice = Blocks.iceSnow.variantRegions(), rocks = Blocks.snowBoulder.variantRegions();
        int xe = Math.min((cx + 1) * chunk, world.width()), ye = Math.min((cy + 1) * chunk, world.height());

        for(int x = cx * chunk; x < xe; x++){
            for(int y = cy * chunk; y < ye; y++){
                Tile tile = world.rawTile(x, y);
                Floor floor = tile.floor();
                float wx = tile.worldx(), wy = tile.worldy();
                int pick = Mathf.randomSeed(tile.pos(), 0, Integer.MAX_VALUE - 1);
                int kind = kind(x, y);
                TextureRegion plain = kinds[kind];

                if(covered(tile)){
                    if(icy(x, y) && ice != null && ice.length > 0){
                        rect(c, ground, ice[pick % ice.length], wx, wy);
                    }else{
                        rect(c, ground, plain, wx, wy);
                        if(rims[kind] != null && rimmed(tile, kind)) rect(c, rimLayer, rims[kind], wx, wy);
                    }
                    Floor ore = tile.overlay();
                    if(ore != Blocks.air && ore.variantRegions() != null && ore.variantRegions().length > 0){
                        TextureRegion[] v = ore.variantRegions();
                        rect(c, oreLayer, v[Mathf.randomSeed(tile.pos(), 0, Math.max(0, v.length - 1))], wx, wy);
                    }
                }else if(floor != Blocks.air){
                    melt(c, tile, plain);
                    shore(c, tile);
                }

                Block block = tile.block();
                if(Aquilo.heated(x, y)) continue;
                if(block instanceof StaticWall && walls != null && walls.length > 0){
                    rect(c, wallLayer, walls[pick % walls.length], wx, wy);
                }else if(block instanceof Prop && rocks != null && rocks.length > 0){
                    rect(c, rockLayer, rocks[Mathf.randomSeed(tile.pos(), 0, Math.max(0, rocks.length - 1))], wx, wy);
                }
            }
        }
    }

    private static FloatSeq out(Chunk c, int layer, Texture texture){
        FloatSeq s = c.parts[layer].get(texture);
        if(s == null) c.parts[layer].put(texture, s = new FloatSeq(24 * 64));
        return s;
    }

    private static void rect(Chunk c, int layer, TextureRegion r, float x, float y){
        float w = r.width * Draw.scl / 2f, h = r.height * Draw.scl / 2f, white = Color.whiteFloatBits;
        quad(out(c, layer, r.texture), x - w, y - h, x + w, y + h, r.u, r.v, r.u2, r.v2, white, white, white, white);
    }

    private static void quad(FloatSeq s, float x0, float y0, float x1, float y1, float u, float v, float u2, float v2,
                             float bl, float tl, float tr, float br){
        float mix = Color.clearFloatBits;
        s.addAll(x0, y0, bl, u, v2, mix);
        s.addAll(x0, y1, tl, u, v, mix);
        s.addAll(x1, y1, tr, u2, v, mix);
        s.addAll(x1, y0, br, u2, v2, mix);
    }

    private static void cap(Building build){
        if(cover == null) cover = Core.atlas.find("modularis-building-snow-overlay");
        if(!Core.atlas.isFound(cover)) return;

        int size = build.block.size;
        float span = size * tilesize, left = build.x - span / 2f, bottom = build.y - span / 2f;
        float period = 3f, step = 1f / 32f;
        float ox = Mathf.randomSeed(build.pos(), 0, 95) * step, oy = Mathf.randomSeed(build.pos() * 7L + 3L, 0, 95) * step;
        piece.texture = cover.texture;
        for(float px = 0f, tx = ox; px < size - 0.001f; tx = 0f){
            float w = Math.min(period - tx, size - px);
            for(float py = 0f, ty = oy; py < size - 0.001f; ty = 0f){
                float h = Math.min(period - ty, size - py);
                piece.set(cover.u + (cover.u2 - cover.u) * tx / period, cover.v2 + (cover.v - cover.v2) * (ty + h) / period,
                    cover.u + (cover.u2 - cover.u) * (tx + w) / period, cover.v2 + (cover.v - cover.v2) * ty / period);
                Draw.rect(piece, left + (px + w / 2f) * tilesize, bottom + (py + h / 2f) * tilesize, w * tilesize, h * tilesize);
                py += h;
            }
            px += w;
        }
    }

    private static void collect(){
        Seq<TextureRegion> k = new Seq<>(), r = new Seq<>();
        TextureRegion[] base = Blocks.snow.variantRegions();
        if(base != null){
            for(TextureRegion t : base){
                k.add(t);
                r.add((TextureRegion)null);
            }
        }
        for(int i = 1; ; i++){
            TextureRegion t = Core.atlas.find("modularis-snow-alt" + i);
            if(!Core.atlas.isFound(t)) break;
            TextureRegion rim = Core.atlas.find("modularis-snow-alt" + i + "-edge");
            k.add(t);
            r.add(Core.atlas.isFound(rim) ? rim : null);
        }
        kinds = k.toArray(TextureRegion.class);
        rims = r.toArray(TextureRegion.class);
    }

    private static int kind(int x, int y){
        return Mathf.randomSeed(Point2.pack(x, y) * 31L + 7L, 0, kinds.length - 1);
    }

    private static boolean rare(int x, int y){
        return Mathf.randomSeed(Point2.pack(x, y) * 17L + 991L) < 0.012f;
    }

    private static boolean icy(int x, int y){
        if(!rare(x, y)) return false;
        for(Point2 p : Geometry.d8){
            if(rare(x + p.x, y + p.y)) return false;
        }
        return true;
    }

    private static boolean rimmed(Tile tile, int kind){
        boolean seam = false;
        for(Point2 p : Geometry.d8){
            Tile o = tile.nearby(p);
            if(!covered(o)) return false;
            if(kind(o.x, o.y) != kind || icy(o.x, o.y)) seam = true;
        }
        return seam;
    }

    private static boolean covered(@Nullable Tile tile){
        if(tile == null) return false;
        Floor floor = tile.floor();
        return floor != Blocks.air && !floor.isLiquid && !floor.isDeep() && !Aquilo.heated(tile.x, tile.y);
    }

    private static float bank(Tile tile, int cx, int cy){
        int n = 0;
        if(covered(tile.nearby(cx, 0))) n++;
        if(covered(tile.nearby(0, cy))) n++;
        if(covered(tile.nearby(cx, cy))) n++;
        return n == 0 ? 0f : n == 3 ? 0.9f : n == 2 ? 0.7f : 0.35f;
    }

    private static float rime(Tile tile, int cx, int cy){
        if(tile.floor().liquidDrop != Liquids.water || Aquilo.heated(tile.x, tile.y)) return 0f;
        float n = Simplex.noise2d(41, 3, 0.55, 1f / 9f, tile.x + (cx + 1) / 2f, tile.y + (cy + 1) / 2f);
        return Mathf.clamp((n - 0.58f) * 4f) * 0.42f;
    }

    private static float cold(Tile tile, int cx, int cy){
        return Math.max(bank(tile, cx, cy), rime(tile, cx, cy));
    }

    private static void melt(Chunk c, Tile tile, TextureRegion region){
        float bl = cold(tile, -1, -1), tl = cold(tile, -1, 1), tr = cold(tile, 1, 1), br = cold(tile, 1, -1);
        if(bl + tl + tr + br <= 0f) return;

        float h = tilesize / 2f, x = tile.worldx(), y = tile.worldy();
        quad(out(c, waterLayer, region.texture), x - h, y - h, x + h, y + h, region.u, region.v, region.u2, region.v2,
            tint(bl), tint(tl), tint(tr), tint(br));
    }

    private static float tint(float alpha){
        return Color.toFloatBits(1f, 1f, 1f, alpha);
    }

    private static void shore(Chunk c, Tile tile){
        if(!edgeTried){
            edgeTried = true;
            try{
                edge = Floor.class.getDeclaredMethod("edge", int.class, int.class, int.class, int.class);
                edge.setAccessible(true);
            }catch(Throwable t){
                Log.err(t);
            }
        }
        if(edge == null) return;

        for(Point2 p : Geometry.d8){
            if(!covered(tile.nearby(p))) continue;
            try{
                TextureRegion r = (TextureRegion)edge.invoke(Blocks.snow, (int)tile.x, (int)tile.y, 1 - p.x, 1 - p.y);
                if(r != null) rect(c, shoreLayer, r, tile.worldx(), tile.worldy());
            }catch(Throwable t){
                edge = null;
                Log.err(t);
                return;
            }
        }
    }
}
