//! Bumper Bears: push the other one off the ice. It melts at the edge, and the button is a charge. First to three.
use super::*;

const BIG: f32 = 8.2;
const SMALL: f32 = 3.4;
const ROUNDS: u8 = 3;
const R: f32 = 0.72;
/// Seconds until the ice is at its smallest.
const MELT: f32 = 26.0;

pub struct SumoGame {
    me: usize,
    t: f32,
    /// Since this bout began. Everybody stands still for the first moment.
    bout: f32,
    p: V3,
    vel: V3,
    h: f32,
    walk: f32,
    foe: V3,
    foe_to: V3,
    foe_vel: V3,
    foe_h: f32,
    foe_walk: f32,
    dash: f32,
    wait: f32,
    foe_dash: f32,
    /// How often I fell, and how often the other one did. Each phone counts only its own falls.
    falls: u8,
    foe_falls: u8,
    down: f32,
    foe_down: f32,
    bump: f32,
    hit: V3,
    held: u8,
    fx: u8,
}
impl SumoGame {
    pub fn new(me: usize, _seed: u32) -> SumoGame {
        let mut g = SumoGame {
            me, t: 0.0, bout: 0.0, p: V3::default(), vel: V3::default(), h: 0.0, walk: 0.0, foe: V3::default(), foe_to: V3::default(), foe_vel: V3::default(),
            foe_h: 0.0, foe_walk: 0.0, dash: 0.0, wait: 0.0, foe_dash: 0.0, falls: 0, foe_falls: 0, down: 0.0, foe_down: 0.0, bump: 0.0, hit: V3::default(), held: 0, fx: 0,
        };
        g.stand();
        g.foe = -g.p;
        g.foe_to = g.foe;
        g.foe_h = heading(g.p);
        g
    }
    fn side(&self) -> f32 {
        if self.me == 0 { 1.0 } else { -1.0 }
    }
    fn stand(&mut self) {
        self.p = v(0.0, 0.0, self.side() * 2.6);
        self.h = heading(-self.p);
        (self.vel, self.dash, self.wait, self.bout) = (V3::default(), 0.0, 0.5, 0.0);
    }
    fn ice(&self) -> f32 {
        BIG + (SMALL - BIG) * ((self.bout - 3.0) / MELT).clamp(0.0, 1.0)
    }
    fn over(&self) -> bool {
        self.falls >= ROUNDS || self.foe_falls >= ROUNDS
    }
}
impl Game for SumoGame {
    fn step(&mut self, dt: f32, inp: Input) {
        self.t += dt;
        self.bout += dt;
        let press = inp.buttons & !self.held;
        self.held = inp.buttons;
        self.bump = (self.bump - dt).max(0.0);
        self.wait = (self.wait - dt).max(0.0);
        self.dash = (self.dash - dt).max(0.0);
        self.foe_dash = (self.foe_dash - dt).max(0.0);
        if self.foe_down > 0.0 {
            self.foe_down -= dt;
            self.foe_vel.y -= 16.0 * dt;
            self.foe = self.foe + self.foe_vel * dt;
            if self.foe_down <= 0.0 && !self.over() {
                // Everybody back to the middle.
                self.foe = v(0.0, 0.0, -self.side() * 2.6);
                (self.foe_to, self.foe_vel) = (self.foe, V3::default());
                self.stand();
            }
        } else {
            self.foe_to = self.foe_to + self.foe_vel * dt;
            self.foe = self.foe.lerp(self.foe_to, ease(14.0, dt));
            self.foe_walk += self.foe_vel.flat() * dt * 2.4;
        }
        if self.down > 0.0 {
            self.down -= dt;
            self.vel.y -= 16.0 * dt;
            self.p = self.p + self.vel * dt;
            if self.down <= 0.0 && !self.over() {
                self.stand();
            }
            return;
        }
        let s = self.side();
        let push = if self.over() || self.bout < 0.8 { V3::default() } else { v(inp.x * s, 0.0, inp.y * s) };
        if press & BTN_A != 0 && self.wait <= 0.0 && !self.over() && self.bout > 0.8 {
            let d = if push.flat() > 0.2 { push.norm() } else { dir(self.h) };
            self.vel = self.vel * 0.3 + d * 12.5;
            self.dash = 0.34;
            self.wait = 1.25;
            self.fx |= FX_TAP;
        }
        // Ice: slow to start and slow to stop.
        let grip = if self.dash > 0.0 { 0.6 } else { 3.1 };
        self.vel = self.vel.lerp(push * 6.6, ease(grip, dt));
        self.vel.y = 0.0;
        self.p = self.p + self.vel * dt;
        self.walk += self.vel.flat() * dt * 2.4;
        if push.flat() > 0.15 {
            self.h += turn(self.h, heading(push)) * ease(12.0, dt);
        }
        // I only work out what the bump does to me. The other phone does the same for its bear.
        let d = self.p - self.foe;
        let l = d.flat();
        if l < R * 2.0 && self.foe_down <= 0.0 && self.bout > 0.3 {
            let n = if l > 0.01 { v(d.x / l, 0.0, d.z / l) } else { v(0.0, 0.0, s) };
            self.p = self.p + n * ((R * 2.0 - l) * 0.5);
            let speed = (self.foe_vel - self.vel).dot(n);
            if speed > 0.0 && self.bump <= 0.0 {
                let hard = if self.foe_dash > 0.0 { 1.75 } else { 1.0 } * if self.dash > 0.0 { 0.6 } else { 1.0 };
                self.vel = self.vel + n * (speed * hard + 1.2);
                self.bump = 0.22;
                self.hit = (self.p + self.foe) * 0.5 + v(0.0, 0.7, 0.0);
                self.fx |= if speed > 6.0 { FX_HIT } else { FX_LAND };
            }
        }
        if self.p.flat() > self.ice() && !self.over() {
            self.falls += 1;
            self.down = 1.5;
            self.vel = self.vel + v(self.p.x, 0.0, self.p.z).norm() * 2.5;
            self.vel.y = 2.0;
            self.fx |= FX_HIT;
        }
    }
    fn draw(&self, d: &mut Draw) {
        let r = self.ice();
        // The floe: a slab with a snowy top, and cracks where it breaks next.
        let low = self.t.sin() * 0.05;
        let at = At::new(v(0.0, low, 0.0), 0.0);
        d.drum(&at, v(0.0, -0.45, 0.0), r * 0.9, r, 0.44, 30, false, rgb(0x8FD3EE));
        d.drum(&at, v(0.0, -0.06, 0.0), r, r * 0.985, 0.06, 30, false, rgb(0xEAF6FF));
        d.drum(&at, v(0.0, 0.0, 0.0), SMALL, SMALL, 0.012, 30, false, rgb(0xD6ECFA));
        d.drum(&at, v(0.0, 0.006, 0.0), SMALL * 0.94, SMALL * 0.94, 0.012, 30, false, rgb(0xEAF6FF));
        let heart = At::full(v(0.0, low + 0.01, 0.0), if self.me == 0 { 0.0 } else { core::f32::consts::PI }, -1.571, 0.0, 1.0);
        d.heart(&heart, V3::default(), 1.1, 0.02, rgb(0xF7A8BC));
        for i in 0..26 {
            let a = i as f32 / 26.0 * core::f32::consts::TAU;
            let b = (self.t * 1.6 + i as f32 * 1.7).sin();
            let q = v(a.cos() * (r + 0.55 + b * 0.18), -0.62 + b * 0.05, a.sin() * (r + 0.55 + b * 0.18));
            d.boxy(&At::full(q, a * 2.0, b * 0.1, 0.0, 1.0), V3::default(), v(0.34, 0.1, 0.22), rgb(0xCDEBFA));
        }
        let mut one = |p: V3, h: f32, walk: f32, dash: f32, falling: bool, col: Col| {
            if p.y < -7.0 {
                return;
            }
            if !falling {
                d.shadow(p + v(0.0, 0.04, 0.0), 1.05);
            }
            let lean = if dash > 0.0 { -0.45 } else { 0.0 };
            let spin = if falling { p.y * 1.3 } else { 0.0 };
            d.bear(&At::full(p + v(0.0, walk.sin().abs() * 0.1, 0.0), h, lean + spin, 0.0, 1.2), col, if dash > 0.0 { 1.0 } else { walk.sin() * 0.6 });
            if dash > 0.0 {
                for i in 1..5 {
                    let k = i as f32;
                    d.ball(&At::new(p - dir(h) * (0.5 + k * 0.42) + v((k * 7.0).sin() * 0.25, 0.25, 0.0), k), V3::default(), v(1.0, 1.0, 1.0) * (0.24 - k * 0.04), SNOW);
                }
            }
        };
        one(self.p, self.h, self.walk, self.dash, self.down > 0.0, RED);
        one(self.foe, self.foe_h, self.foe_walk, self.foe_dash, self.foe_down > 0.0, rgb(0x4E8FD8));
        if self.down <= 0.0 {
            d.blob(self.p + v(0.0, 0.05, 0.0), 1.35, GOLD, if self.wait <= 0.0 { 0.4 } else { 0.12 });
        }
        if self.bump > 0.0 {
            let k = 1.0 - self.bump / 0.22;
            for i in 0..8 {
                let a = i as f32 / 8.0 * core::f32::consts::TAU;
                d.boxy(&At::new(self.hit + v(a.cos(), a.sin() * 0.6, a.sin()) * (0.3 + k), a), V3::default(), v(1.0, 1.0, 1.0) * (0.13 * (1.0 - k)), GOLD);
            }
        }
    }
    fn scene(&self, d: &mut Draw) {
        let up = v(0.0, -400.0, 0.0);
        for i in -9..9 {
            for j in -11..11 {
                let (x, z) = (i as f32 * 4.0, j as f32 * 4.0);
                let c = mix(rgb(0x1E4E7A), rgb(0x2C6C9A), ((i * 7 + j * 13) as f32).sin() * 0.5 + 0.5);
                d.quad(v(x, -0.9, z), v(x + 4.0, -0.9, z), v(x + 4.0, -0.9, z + 4.0), v(x, -0.9, z + 4.0), up, c);
            }
        }
        // Icebergs all around, and penguins who came to watch.
        let mut r = Rng::new(21);
        for i in 0..22 {
            let a = i as f32 / 22.0 * core::f32::consts::TAU + r.range(-0.1, 0.1);
            let far = r.range(13.0, 20.0);
            let p = v(a.cos() * far * 0.8, -0.9, a.sin() * far);
            let s = r.range(0.8, 2.0);
            d.drum(&At::new(p, a), v(0.0, s * 0.3, 0.0), s * 1.3, s * 1.1, s * 0.3, 7, false, rgb(0xBFE3F5));
            if i % 2 == 0 {
                d.drum(&At::new(p, a * 2.0), v(0.1, s, 0.0), s * 0.9, s * 0.2, s * 0.7, 6, false, rgb(0xE6F5FF));
            } else {
                let at = At::new(p + v(0.0, s * 0.6, 0.0), heading(-p));
                d.ball(&at, v(0.0, 0.5, 0.0), v(0.38, 0.52, 0.36), rgb(0x2B2F45));
                d.ball(&at, v(0.0, 0.45, -0.12), v(0.27, 0.42, 0.28), SNOW);
                d.ball(&at, v(0.0, 1.08, 0.0), v(0.28, 0.27, 0.28), rgb(0x2B2F45));
                d.drum(&At::full(at.at(v(0.0, 1.05, -0.3)), heading(-p), -1.571, 0.0, 1.0), V3::default(), 0.08, 0.0, 0.12, 5, false, GOLD);
                for k in [-1.0f32, 1.0] {
                    d.boxy(&at, v(k * 0.11, 1.14, -0.25), v(0.03, 0.045, 0.02), SNOW);
                }
                d.drum(&at, v(0.0, 0.84, 0.0), 0.27, 0.24, 0.06, 8, false, if i % 4 == 1 { RED } else { rgb(0x4E8FD8) });
            }
        }
    }
    fn camera(&self, aspect: f32) -> (V3, V3, f32) {
        let fov = 0.74f32;
        let far = ((BIG + 0.8) / (aspect * (fov * 0.5).tan())).clamp(24.0, 42.0);
        (v(0.0, far * 0.82, self.side() * far * 0.57), v(0.0, 0.0, self.side() * 0.8), fov)
    }
    fn look(&self) -> Look {
        Look { top: rgb(0x22305E), low: rgb(0x6FA9CF), fog: 0.005 }
    }
    fn pack(&self, w: &mut Wr) {
        for x in [self.p.x, self.p.z, self.vel.x, self.vel.z] {
            w.f(x.clamp(-31.0, 31.0), 32.0);
        }
        w.f(turn(0.0, self.h), 3.2);
        w.u8(self.falls | ((self.dash > 0.0) as u8) << 3 | ((self.down > 0.0) as u8) << 4);
    }
    fn unpack(&mut self, r: &mut Rd) {
        let p = v(r.f(32.0), 0.0, r.f(32.0));
        let vel = v(r.f(32.0), 0.0, r.f(32.0));
        let h = r.f(3.2);
        let b = r.u8();
        let falls = (b & 7).min(ROUNDS);
        if falls > self.foe_falls {
            self.foe_falls = falls;
            self.foe_down = 1.5;
            self.foe_vel = vel + v(0.0, 2.0, 0.0);
            self.fx |= FX_GOOD;
            return;
        }
        if self.foe_down > 0.0 || b & 16 != 0 {
            return;
        }
        (self.foe_to, self.foe_vel, self.foe_h) = (p, vel, h);
        if b & 8 != 0 {
            self.foe_dash = self.foe_dash.max(0.14);
        }
    }
    fn outcome(&self) -> Option<Outcome> {
        match (self.falls >= ROUNDS, self.foe_falls >= ROUNDS) {
            (true, true) => Some(Outcome::Draw),
            (true, _) => Some(Outcome::Lose),
            (_, true) => Some(Outcome::Win),
            _ => None,
        }
    }
    fn hud(&self) -> Hud {
        Hud { mine: self.foe_falls as f32, theirs: self.falls as f32, a: (self.wait <= 0.0) as u8 as f32, b: 0.0, c: 0.0 }
    }
    fn fx(&mut self) -> u8 {
        core::mem::take(&mut self.fx)
    }
    fn think(&self, level: f32) -> Input {
        let s = self.side();
        let edge = self.p.flat() / self.ice();
        let to = self.foe + self.foe_vel * (0.15 + level * 0.2) - self.p;
        let round = v(-to.z, 0.0, to.x).norm() * ((self.t * 0.7 + s).sin() * (1.2 - level * 0.6));
        let home = v(-self.p.x, 0.0, -self.p.z) * (if edge > 0.72 { 2.5 } else { 0.15 });
        let g = (to.norm() + round + home).norm();
        // The further it gets, the braver: a bout always ends.
        let near = to.flat() < 3.2 + level;
        let beat = (self.t * (0.8 + level * 0.9) + s * 0.3).fract() < 0.1;
        Input { x: g.x * s, y: g.z * s, buttons: if near && beat && edge < 0.8 { BTN_A } else { 0 } }
    }
}
