//! Snowball Fight: run, hide behind the snow walls, and throw. Five hits and you are a snowman.
use super::*;

const W: f32 = 8.0;
const H: f32 = 12.5;
const LIVES: u8 = 5;
const SPEED: f32 = 15.0;
/// Throws get quicker as a round goes on, so a careful standoff still ends.
fn pace(t: f32) -> f32 {
    SPEED + (t * 0.14).min(11.0)
}

struct Wall {
    p: V3,
    r: f32,
    tree: bool,
}
#[derive(Clone, Copy)]
struct Ball {
    p: V3,
    vel: V3,
    life: f32,
    mine: bool,
}
struct Puff {
    p: V3,
    t: f32,
}

pub struct SnowGame {
    me: usize,
    t: f32,
    walls: Vec<Wall>,
    p: V3,
    h: f32,
    walk: f32,
    foe: V3,
    foe_to: V3,
    foe_vel: V3,
    foe_h: f32,
    foe_walk: f32,
    vel: V3,
    hp: u8,
    foe_hp: u8,
    ammo: f32,
    wait: f32,
    safe: f32,
    balls: Vec<Ball>,
    puffs: Vec<Puff>,
    shots: u8,
    last: (V3, V3),
    seen: u8,
    fresh: bool,
    held: u8,
    fx: u8,
}

impl SnowGame {
    pub fn new(me: usize, seed: u32) -> SnowGame {
        let mut rng = Rng::new(seed);
        let mut walls = vec![Wall { p: V3::default(), r: 1.25, tree: true }];
        for _ in 0..300 {
            if walls.len() >= 11 {
                break;
            }
            let p = v(rng.range(-W + 1.5, W - 1.5), 0.0, rng.range(1.8, H - 3.6));
            let r = rng.range(0.75, 1.15);
            if walls.iter().all(|w| (w.p - p).flat() > w.r + r + 1.7) {
                let tree = rng.f() < 0.4;
                // Mirrored, so neither side has the better cover.
                walls.push(Wall { p, r, tree });
                walls.push(Wall { p: -p, r, tree });
            }
        }
        let s = if me == 0 { 1.0 } else { -1.0 };
        let home = v(0.0, 0.0, s * (H - 1.6));
        SnowGame {
            me, t: 0.0, walls, p: home, h: heading(-home), walk: 0.0, foe: -home, foe_to: -home, foe_vel: V3::default(), foe_h: heading(home), foe_walk: 0.0,
            vel: V3::default(), hp: LIVES, foe_hp: LIVES, ammo: 3.0, wait: 0.0, safe: 0.0, balls: Vec::new(), puffs: Vec::new(), shots: 0,
            last: (V3::default(), V3::default()), seen: 0, fresh: true, held: 0, fx: 0,
        }
    }
    fn hits_wall(&self, p: V3, pad: f32) -> bool {
        self.walls.iter().any(|w| (w.p - p).flat() < w.r + pad)
    }
    fn clear_shot(&self, a: V3, b: V3) -> bool {
        (1..20).all(|i| !self.hits_wall(a.lerp(b, i as f32 / 20.0), 0.2))
    }
    fn burst(&mut self, p: V3) {
        self.puffs.push(Puff { p, t: 0.45 });
    }
}

impl Game for SnowGame {
    fn step(&mut self, dt: f32, inp: Input) {
        self.t += dt;
        let press = inp.buttons & !self.held;
        self.held = inp.buttons;
        let s = if self.me == 0 { 1.0 } else { -1.0 };
        let over = self.hp == 0 || self.foe_hp == 0;
        let push = if over { V3::default() } else { v(inp.x * s, 0.0, inp.y * s) };
        self.vel = self.vel.lerp(push * 6.4, ease(12.0, dt));
        self.p = self.p + self.vel * dt;
        for w in &self.walls {
            let d = self.p - w.p;
            let need = w.r + 0.45;
            if d.flat() < need {
                self.p = w.p + v(d.x, 0.0, d.z).norm() * need;
            }
        }
        self.p.x = self.p.x.clamp(-W + 0.5, W - 0.5);
        self.p.z = self.p.z.clamp(-H + 0.5, H - 0.5);
        self.walk += self.vel.flat() * dt * 2.6;
        // Looks where it runs, and turns to the other player to throw.
        let seen = (self.foe - self.p).flat() < 17.0;
        let want = if self.wait > 0.15 && seen || push.flat() < 0.15 { heading(self.foe - self.p) } else { heading(push) };
        self.h += turn(self.h, want) * ease(14.0, dt);
        self.wait = (self.wait - dt).max(0.0);
        self.safe = (self.safe - dt).max(0.0);
        self.ammo = (self.ammo + dt / 0.95).min(3.0);
        if press & BTN_A != 0 && self.wait <= 0.0 && self.ammo >= 1.0 && !over {
            self.ammo -= 1.0;
            self.wait = 0.36;
            // Aimed a little ahead of a running target.
            let lead = (self.foe - self.p).flat() / pace(self.t) * 0.55;
            let d = (self.foe + self.foe_vel * lead - self.p).norm();
            let from = self.p + v(d.x, 0.0, d.z) * 0.6 + v(0.0, 0.95, 0.0);
            let vel = v(d.x, 0.0, d.z).norm() * pace(self.t);
            self.balls.push(Ball { p: from, vel, life: 1.7, mine: true });
            self.last = (from, vel);
            self.shots = self.shots.wrapping_add(1);
            self.fx |= FX_TAP;
        }
        let mut keep = Vec::with_capacity(self.balls.len());
        for mut b in core::mem::take(&mut self.balls) {
            b.p = b.p + b.vel * dt;
            b.life -= dt;
            let target = if b.mine { self.foe } else { self.p };
            if self.hits_wall(b.p, 0.1) || b.p.x.abs() > W + 0.4 || b.p.z.abs() > H + 0.4 || b.life <= 0.0 {
                self.burst(b.p);
            } else if (target - b.p).flat() < 0.72 {
                self.burst(b.p);
                // Each phone decides only whether *it* was hit, so what you dodge on your screen is a dodge.
                if !b.mine && self.safe <= 0.0 && !over {
                    self.hp = self.hp.saturating_sub(1);
                    self.safe = 1.0;
                    self.fx |= FX_HIT;
                }
            } else {
                keep.push(b);
            }
        }
        self.balls = keep;
        for p in &mut self.puffs {
            p.t -= dt;
        }
        self.puffs.retain(|p| p.t > 0.0);
        self.foe_to = self.foe_to + self.foe_vel * dt;
        self.foe = self.foe.lerp(self.foe_to, ease(13.0, dt));
        self.foe_walk += self.foe_vel.flat() * dt * 2.6;
    }
    fn draw(&self, d: &mut Draw) {
        let mut one = |p: V3, h: f32, walk: f32, hp: u8, safe: bool, col: Col| {
            if hp == 0 {
                let at = At::new(p, h);
                d.ball(&at, v(0.0, 0.5, 0.0), v(0.7, 0.62, 0.7), SNOW);
                d.ball(&at, v(0.0, 1.35, 0.0), v(0.46, 0.44, 0.46), SNOW);
                d.drum(&at, v(0.0, 1.9, 0.0), 0.36, 0.32, 0.22, 9, false, col);
                d.drum(&At::full(p + v(0.0, 1.35, 0.0) + dir(h) * 0.6, h, -1.571, 0.0, 1.0), V3::default(), 0.08, 0.0, 0.22, 6, false, GOLD);
                return;
            }
            d.shadow(p + v(0.0, 0.03, 0.0), 0.95);
            if safe && (self.t * 16.0) as i32 % 2 == 0 {
                return;
            }
            d.bear(&At::new(p + v(0.0, walk.sin().abs() * 0.12, 0.0), h), col, walk.sin() * 0.7);
        };
        one(self.p, self.h, self.walk, self.hp, self.safe > 0.0, RED);
        one(self.foe, self.foe_h, self.foe_walk, self.foe_hp, false, rgb(0x4E8FD8));
        if self.hp > 0 {
            d.blob(self.p + v(0.0, 0.05, 0.0), 1.25, GOLD, 0.35);
        }
        for b in &self.balls {
            d.ball(&At::new(b.p, self.t * 9.0), V3::default(), v(0.24, 0.24, 0.24), if b.mine { rgb(0xFFFFFF) } else { rgb(0xFFD9E2) });
            d.shadow(v(b.p.x, 0.04, b.p.z), 0.36);
        }
        for p in &self.puffs {
            let k = 1.0 - p.t / 0.45;
            for i in 0..7 {
                let a = i as f32 * 0.9;
                let q = p.p + v(a.cos() * k * 1.1, k * 0.6 - k * k, a.sin() * k * 1.1);
                d.ball(&At::new(q, a), V3::default(), v(1.0, 1.0, 1.0) * (0.17 * (1.0 - k)), SNOW);
            }
        }
        let mut rng = Rng::new(77);
        for _ in 0..70 {
            let (x, y, z, s) = (rng.range(-11.0, 11.0), rng.range(0.0, 9.0), rng.range(-15.0, 15.0), rng.range(0.6, 1.4));
            let q = v(x + (self.t * s + z).sin() * 0.6, 9.0 - (self.t * s * 1.2 + y).rem_euclid(9.0), z);
            d.boxy(&At::new(q, x), V3::default(), v(0.045, 0.045, 0.045), rgb(0xFFFFFF));
        }
    }
    fn scene(&self, d: &mut Draw) {
        let up = v(0.0, -400.0, 0.0);
        for i in -8..8 {
            for j in -9..9 {
                let (x, z) = (i as f32 * 3.0, j as f32 * 3.0);
                let inside = x >= -9.0 && x < 9.0 && z >= -14.0 && z < 14.0;
                let c = if !inside { rgb(0xB9A9D6) } else if (i + j) & 1 == 0 { rgb(0xE4DCF2) } else { rgb(0xDCD2EE) };
                d.quad(v(x, 0.0, z), v(x + 3.0, 0.0, z), v(x + 3.0, 0.0, z + 3.0), v(x, 0.0, z + 3.0), up, c);
            }
        }
        let mut rng = Rng::new(3);
        for i in 0..64 {
            let k = i as f32 / 16.0;
            let side = i / 16;
            let u = (k.fract() * 2.0 - 1.0) * if side < 2 { W + 1.0 } else { H + 1.0 };
            let p = match side {
                0 => v(u, 0.0, H + 0.9),
                1 => v(u, 0.0, -H - 0.9),
                2 => v(W + 0.9, 0.0, u),
                _ => v(-W - 0.9, 0.0, u),
            };
            d.ball(&At::new(p, i as f32), v(0.0, 0.1, 0.0), v(0.9, rng.range(0.6, 0.95), 0.9), SNOW);
        }
        let mut pine = |p: V3, s: f32| {
            let at = At::full(p, s * 9.0, 0.0, 0.0, s);
            d.drum(&at, v(0.0, 0.3, 0.0), 0.25, 0.22, 0.4, 6, false, WINE);
            for k in 0..3 {
                let f = k as f32;
                d.drum(&at, v(0.0, 1.0 + f * 0.75, 0.0), 1.05 - f * 0.26, 0.12, 0.5, 8, false, rgb(0x8C3B63));
                d.drum(&at, v(0.0, 1.28 + f * 0.75, 0.0), 0.70 - f * 0.18, 0.1, 0.26, 8, false, SNOW);
            }
        };
        for w in &self.walls {
            if w.tree {
                pine(w.p, w.r * 1.05);
            }
        }
        for i in 0..18 {
            let s = if i % 2 == 0 { 1.0 } else { -1.0 };
            pine(v(s * rng.range(W + 3.0, W + 9.0), 0.0, -14.0 + i as f32 * 1.7), rng.range(1.0, 1.8));
        }
        for w in &self.walls {
            if !w.tree {
                let at = At::full(w.p, w.p.x, 0.0, 0.0, w.r);
                d.ball(&at, v(0.0, 0.3, 0.0), v(1.0, 0.95, 1.0), rgb(0xF6F0FC));
                d.ball(&at, v(0.55, 0.2, 0.3), v(0.6, 0.6, 0.6), rgb(0xF6F0FC));
                d.ball(&at, v(-0.5, 0.15, -0.35), v(0.6, 0.55, 0.6), rgb(0xF6F0FC));
            }
        }
    }
    fn camera(&self, aspect: f32) -> (V3, V3, f32) {
        let s = if self.me == 0 { 1.0 } else { -1.0 };
        let fov = 0.72f32;
        let far = (W + 1.4) / (aspect * (fov * 0.5).tan());
        // Lying down, the phone is wide enough at once, and the length of the field decides.
        let far = far.clamp(34.0, 46.0);
        (v(0.0, far * 0.86, s * far * 0.50), v(0.0, 0.0, s * 1.2), fov)
    }
    fn look(&self) -> Look {
        Look { top: rgb(0x3A2A63), low: rgb(0xB9A9D6), fog: 0.004 }
    }
    fn pack(&self, w: &mut Wr) {
        for x in [self.p.x, self.p.z, self.vel.x, self.vel.z, self.last.0.x, self.last.0.z, self.last.1.x, self.last.1.z] {
            w.f(x, 32.0);
        }
        w.f(turn(0.0, self.h), 3.2);
        w.u8(self.hp);
        w.u8(self.shots);
    }
    fn unpack(&mut self, r: &mut Rd) {
        self.foe_to = v(r.f(32.0), 0.0, r.f(32.0));
        self.foe_vel = v(r.f(32.0), 0.0, r.f(32.0));
        let from = v(r.f(32.0), 0.95, r.f(32.0));
        let vel = v(r.f(32.0), 0.0, r.f(32.0));
        self.foe_h = r.f(3.2);
        self.foe_hp = r.u8().min(LIVES);
        let n = r.u8();
        if self.fresh {
            self.fresh = false;
            self.seen = n;
        }
        if n != self.seen {
            self.seen = n;
            self.balls.push(Ball { p: from, vel, life: 1.7, mine: false });
        }
    }
    fn outcome(&self) -> Option<Outcome> {
        match (self.hp, self.foe_hp) {
            (0, 0) => Some(Outcome::Draw),
            (0, _) => Some(Outcome::Lose),
            (_, 0) => Some(Outcome::Win),
            _ => None,
        }
    }
    fn hud(&self) -> Hud {
        Hud { mine: self.hp as f32, theirs: self.foe_hp as f32, a: self.ammo.floor(), b: 0.0, c: 0.0 }
    }
    fn fx(&mut self) -> u8 {
        core::mem::take(&mut self.fx)
    }
    fn think(&self, level: f32) -> Input {
        let s = if self.me == 0 { 1.0 } else { -1.0 };
        let mut go = v((self.t * 0.9 + s).sin() * 5.5, 0.0, s * (5.5 + (self.t * 0.53).cos() * 3.5)) - self.p;
        for b in self.balls.iter().filter(|b| !b.mine) {
            // It overlooks some throws, fewer when it plays harder.
            let luck = ((b.vel.x * 37.7 + b.vel.z * 11.3).sin() * 0.5 + 0.5) * 0.98;
            if luck > 0.25 + level * 0.5 {
                continue;
            }
            let to = self.p - b.p;
            if to.flat() < 5.0 + level * 3.0 && to.dot(b.vel) > 0.0 {
                let side = v(-b.vel.z, 0.0, b.vel.x).norm();
                go = go + side * (if to.dot(side) >= 0.0 { 1.0 } else { -1.0 }) * (2.0 + 8.0 * level);
            }
        }
        for w in &self.walls {
            let to = self.p - w.p;
            if to.flat() < w.r + 1.0 {
                go = go + v(-to.z, 0.0, to.x).norm() * 3.0 + to.norm() * 1.5;
            }
        }
        let g = go * (0.6 / 1.0f32.max(go.flat() * 0.6));
        let beat = (self.t * (0.7 + level * 0.7)).fract() < 0.08;
        let fire = beat && self.clear_shot(self.p, self.foe);
        Input { x: g.x * s, y: g.z * s, buttons: if fire { BTN_A } else { 0 } }
    }
}
