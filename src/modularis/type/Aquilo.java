package modularis.type;

import arc.*;
import arc.struct.*;
import arc.util.*;
import mindustry.content.*;
import mindustry.game.*;
import mindustry.game.EventType.*;
import mindustry.gen.*;
import mindustry.world.*;
import mindustry.world.blocks.*;
import mindustry.world.blocks.power.*;
import mindustry.world.blocks.storage.*;

import static mindustry.Vars.*;

// No-no! It's not a planet, it's just a mode.
public class Aquilo{
    public static final String setting = "mdl-aquilo", tag = "mdl.aq";
    static final float interval = 30f, freezeAfter = 60f * 5f;

    private static final ObjectIntMap<Block> sides = new ObjectIntMap<>();
    private static final IntFloatMap cold = new IntFloatMap();
    private static @Nullable boolean[] heat;
    private static @Nullable Tiles heatFor;
    private static float timer;
    private static boolean wasOn;

    public static void load(){
        Events.run(Trigger.update, Aquilo::update);
        Events.on(WorldLoadEvent.class, e -> {
            heat = null;
            cold.clear();
            timer = 0f;
        });
    }

    public static boolean on(){
        return state.isGame() && state.rules.tags.containsKey(tag);
    }

    public static boolean heated(int x, int y){
        return heat != null && heatFor == world.tiles && x >= 0 && y >= 0 && x < world.width() && y < world.height() && heat[x + y * world.width()];
    }

    public static boolean frozen(Building b){
        return !b.enabled && b.lastDisabler == null && !exempt(b);
    }

    static boolean exempt(Building b){
        return b instanceof PowerGenerator.GeneratorBuild || b instanceof CoreBlock.CoreBuild || b instanceof ConstructBlock.ConstructBuild;
    }

    static int side(Block block){
        if(sides.isEmpty()){
            sides.put(Blocks.combustionGenerator, 5);
            sides.put(Blocks.steamGenerator, 7);
            sides.put(Blocks.rtgGenerator, 9);
            sides.put(Blocks.differentialGenerator, 11);
            sides.put(Blocks.thoriumReactor, 15);
            sides.put(Blocks.impactReactor, 25);
            sides.put(Blocks.turbineCondenser, 7);
            sides.put(Blocks.chemicalCombustionChamber, 9);
            sides.put(Blocks.pyrolysisGenerator, 11);
            sides.put(Blocks.fluxReactor, 15);
            sides.put(Blocks.neoplasiaReactor, 21);
            sides.put(Blocks.solarPanel, 0);
            sides.put(Blocks.largeSolarPanel, 0);
        }
        return sides.get(block, block instanceof SolarGenerator ? 0 : block.size + 4);
    }

    private static void update(){
        if(!state.isGame()) return;

        if(!net.client() && !headless){
            boolean want = Snowfall.winter() && Core.settings.getBool(Snowfall.setting, true) && Core.settings.getBool(setting, false);
            if(want != state.rules.tags.containsKey(tag)){
                if(want) state.rules.tags.put(tag, "1");
                else state.rules.tags.remove(tag);
                if(net.server()) Call.setRules(state.rules);
            }
        }

        boolean on = on();
        if(on != wasOn){
            wasOn = on;
            if(!on){
                thawAll();
                heat = null;
                Snowfall.refresh();
            }
            timer = 0f;
        }
        if(!on) return;

        timer -= Time.delta;
        if(timer > 0f) return;
        timer = interval;

        warm();
        chill();
    }

    private static void warm(){
        int w = world.width(), h = world.height();
        boolean[] next = new boolean[w * h];
        for(Building b : all()){
            if(!(b instanceof PowerGenerator.GeneratorBuild g) || g.productionEfficiency <= 0f) continue;
            int r = side(b.block) / 2;
            if(r <= 0) continue;
            int x0 = Math.max(b.tile.x - r, 0), x1 = Math.min(b.tile.x + r, w - 1);
            int y0 = Math.max(b.tile.y - r, 0), y1 = Math.min(b.tile.y + r, h - 1);
            for(int x = x0; x <= x1; x++){
                for(int y = y0; y <= y1; y++) next[x + y * w] = true;
            }
        }

        boolean[] last = heatFor == world.tiles ? heat : null;
        for(int i = 0; i < next.length; i++){
            if(last == null ? next[i] : last[i] != next[i]) Snowfall.touch(world.tiles.geti(i));
        }
        heat = next;
        heatFor = world.tiles;
    }

    private static void chill(){
        for(Building b : all()){
            if(exempt(b)) continue;
            if(heated(b.tile.x, b.tile.y)){
                cold.remove(b.id, 0f);
                if(!b.enabled && b.lastDisabler == null && b.allowUpdate()) b.enabled = true;
            }else{
                float c = cold.get(b.id, 0f) + interval;
                cold.put(b.id, c);
                if(c >= freezeAfter && b.enabled){
                    b.enabled = false;
                    b.lastDisabler = null;
                }
            }
        }
    }

    private static final Seq<Building> every = new Seq<>(false);

    private static Seq<Building> all(){
        every.clear();
        for(Tile tile : world.tiles){
            if(tile.build != null && tile.isCenter()) every.add(tile.build);
        }
        return every;
    }

    private static void thawAll(){
        cold.clear();
        for(Building b : all()){
            if(!b.enabled && b.lastDisabler == null && !exempt(b) && b.allowUpdate()) b.enabled = true;
        }
    }
}
