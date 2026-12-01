package modularis.type.units;

import arc.graphics.*;
import arc.graphics.g2d.*;
import arc.math.*;
import arc.util.*;
import mindustry.content.*;
import mindustry.entities.*;
import mindustry.entities.pattern.*;
import mindustry.entities.units.*;
import mindustry.gen.*;
import mindustry.graphics.*;
import mindustry.type.*;

import modularis.type.units.modules.*;

import static mindustry.Vars.*;

public class LaserCannonWeapon extends CannonWeapon{
    public float chargeTicks, beamTicks, coolTicks, dps, burnRadius, range, width;
    public boolean heals;
    public Color color = Color.white;

    private static final float burnInterval = 5f;
    private static final float healPerDamage = 1.5f;

    public LaserCannonWeapon(PlacedModule placed, ModulHinge hinge){
        super(placed, hinge);
        mountType = LaserMount::new;
    }

    public static class LaserMount extends WeaponMount{
        public float charge, beam, cooldown, burnTimer;
        public boolean lit;

        public LaserMount(Weapon weapon){
            super(weapon);
        }
    }

    @Override
    protected void shoot(Unit unit, WeaponMount mount, float shootX, float shootY, float rotation){
    }

    @Override
    public void update(Unit unit, WeaponMount mount){
        LaserMount m = (LaserMount)mount;
        super.update(unit, mount);

        boolean wants = mount.shoot;
        if(m.cooldown > 0f) m.cooldown -= Time.delta;

        if(m.lit){
            if(!wants){
                douse(m);
                return;
            }
            m.beam += Time.delta;
            m.burnTimer += Time.delta;
            if(m.burnTimer >= burnInterval){
                m.burnTimer -= burnInterval;
                burn(unit, mount);
            }
            if(m.beam >= beamTicks) douse(m);
        }else if(wants && m.cooldown <= 0f){
            m.charge += Time.delta;
            if(m.charge >= chargeTicks){
                m.lit = true;
                m.beam = 0f;
                m.burnTimer = burnInterval;
                if(!headless) Sounds.shootLaser.at(unit.x, unit.y, Mathf.random(0.6f, 0.8f), 1.4f);
            }
        }else{
            m.charge = Math.max(m.charge - Time.delta * 2f, 0f);
        }
    }

    private void douse(LaserMount m){
        m.cooldown = coolTicks * Mathf.clamp(m.beam / Math.max(beamTicks, 1f), 0.25f, 1f);
        m.lit = false;
        m.beam = 0f;
        m.charge = 0f;
    }

    private float[] muzzles(){
        return shoot instanceof ShootBarrel b ? b.barrels : new float[]{0f, 0f, 0f};
    }

    private void ends(Unit unit, WeaponMount mount, float bx, float by, float[] out){
        float rotation = unit.rotation - 90f;
        float weaponRotation = rotation + mount.rotation;
        float wx = unit.x + Angles.trnsx(rotation, x, y), wy = unit.y + Angles.trnsy(rotation, x, y);
        float sx = wx + Angles.trnsx(weaponRotation, bx, by), sy = wy + Angles.trnsy(weaponRotation, bx, by);
        float reach = Mathf.clamp(Mathf.dst(sx, sy, mount.aimX, mount.aimY), 4f, range);
        out[0] = sx;
        out[1] = sy;
        out[2] = sx + Angles.trnsx(weaponRotation + 90f, reach);
        out[3] = sy + Angles.trnsy(weaponRotation + 90f, reach);
    }

    private final float[] seg = new float[4];

    private void burn(Unit unit, WeaponMount mount){
        float[] muzzles = muzzles();
        float amount = dps * burnInterval / 60f;
        for(int i = 0; i < muzzles.length; i += 3){
            ends(unit, mount, muzzles[i], muzzles[i + 1], seg);
            float ex = seg[2], ey = seg[3];
            if(!headless) Fx.hitLancer.at(ex, ey, Angles.angle(seg[0], seg[1], ex, ey) + 180f, color);
            if(net.client()) continue;

            Units.nearbyEnemies(unit.team, ex, ey, burnRadius, u -> u.damagePierce(amount));
            indexer.eachBlock(null, ex, ey, burnRadius, b -> b.team != unit.team, b -> b.damage(unit.team, amount));
            if(heals){
                float mend = amount * healPerDamage;
                Units.nearby(unit.team, ex, ey, burnRadius + 4f, u -> {
                    if(u != unit && u.damaged()) u.heal(mend);
                });
                indexer.eachBlock(unit.team, ex, ey, burnRadius + 4f, Building::damaged, b -> b.heal(mend));
            }
        }
    }

    @Override
    public void draw(Unit unit, WeaponMount mount){
        super.draw(unit, mount);
        LaserMount m = (LaserMount)mount;
        if(!m.lit && m.charge <= 0f) return;

        float z = Draw.z();
        Draw.z(Layer.bullet);
        float[] muzzles = muzzles();
        float flicker = 1f + Mathf.absin(Time.time, 1.3f, 0.18f);
        for(int i = 0; i < muzzles.length; i += 3){
            ends(unit, mount, muzzles[i], muzzles[i + 1], seg);
            float sx = seg[0], sy = seg[1], ex = seg[2], ey = seg[3];

            if(m.lit){
                float life = Mathf.clamp(m.beam / 6f) * Mathf.clamp((beamTicks - m.beam) / 20f + 0.35f);
                float w = width * flicker * life;
                Draw.color(color, 0.35f);
                Lines.stroke(w * 2.4f);
                Lines.line(sx, sy, ex, ey);
                Draw.color(color);
                Lines.stroke(w);
                Lines.line(sx, sy, ex, ey);
                Draw.color(Color.white);
                Lines.stroke(w * 0.42f);
                Lines.line(sx, sy, ex, ey);
                Fill.circle(sx, sy, w * 0.9f);
                Draw.color(color);
                Fill.circle(ex, ey, w * 1.5f + burnRadius * 0.35f);
                Draw.color(Color.white);
                Fill.circle(ex, ey, w * 0.8f);
                Drawf.light(sx, sy, ex, ey, w * 7f, color, 0.7f);
            }else{
                float f = Mathf.clamp(m.charge / Math.max(chargeTicks, 1f));
                Draw.color(color, 0.25f + f * 0.6f);
                Lines.stroke(width * 0.35f);
                Lines.circle(sx, sy, width * (1f + 5f * (1f - f)));
                Draw.color(color);
                Fill.circle(sx, sy, width * 1.2f * f);
                Draw.color(Color.white);
                Fill.circle(sx, sy, width * 0.55f * f);
                Drawf.light(sx, sy, width * 10f * f, color, 0.6f * f);
            }
        }
        Draw.reset();
        Draw.z(z);
    }
}
