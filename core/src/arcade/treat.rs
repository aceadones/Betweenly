//! Treat Rain: sweets fall from the sky. Catch what you can in a minute, keep off the chillies, and jump for the stars.
use super::*;

const W: f32 = 4.6;
const TIME: f32 = 60.0;
/// How far apart the two lanes stand.
const GAP: f32 = 3.2;

/// 0 sweet, 1 doughnut, 2 strawberry, 3 heart, 4 star (high up, worth five), 5 chilli, 6 cloud of chillies near the end.
struct Drop {
    t: f32,
    x: f32,
    kind: u8,
    speed: f32,
}
struct Pop {
    p: V3,
    t: f32,
    good: bool,
}
pub struct TreatGame {
    me: usize,
    t: f32,
    drops: Vec<Drop>,
    /// Which of them I caught, and which the other one did.
    got: Vec<bool>,
    x: f32,
    y: f32,
    vx: f32,
    vy: f32,
    walk: f32,
    foe_x: f32,
    foe_y: f32,
    foe_to: (f32, f32),
    foe_vx: f32,
    score: i16,
    foe_score: i16,
    combo: u8,
    dizzy: f32,
    foe_dizzy: bool,
    pops: Vec<Pop>,
    /// The other one's time is up too, so the count is final.
    foe_done: bool,
    held: u8,
    fx: u8,
}
const FALL: f32 = 11.0;
impl TreatGame {
    pub fn new(me: usize, seed: u32) -> TreatGame {
        // Both get the same rain.
        let mut r = Rng::new(seed ^ 0x51);
        let mut drops = Vec::new();
        let (mut t, mut x) = (0.6, 0.0f32);
        while t < TIME - 3.0 {
            let k = t / TIME;
            // Never further from the last one than a quick bear can run.
            x = (x + r.range(-1.0, 1.0) * (2.2 + k * 2.6)).clamp(-W, W);
            let kind = match r.f() {
                q if q < 0.16 + k * 0.12 => 5,
                q if q < 0.38 + k * 0.10 => 0,
                q if q < 0.58 => 1,
                q if q < 0.78 => 2,
                q if q < 0.92 => 3,
                _ => 4,
            };
            drops.push(Drop { t, x, kind, speed: 3.6 + k * 3.2 + r.range(0.0, 0.8) });
            t += r.range(0.42, 0.85) * (1.0 - k * 0.42);
        }
        let n = drops.len();
        TreatGame {
            me, t: 0.0, drops, got: vec![false; n], x: 0.0, y: 0.0, vx: 0.0, vy: 0.0, walk: 0.0, foe_x: 0.0, foe_y: 0.0, foe_to: (0.0, 0.0), foe_vx: 0.0,
            score: 0, foe_score: 0, combo: 0, dizzy: 0.0, foe_dizzy: false, pops: Vec::new(), foe_done: false, held: 0, fx: 0,
        }
    }
    fn height(&self, d: &Drop) -> f32 {
        // Stars stay high: they turn back up at the height of a jump.
        let fall = FALL - (self.t - d.t) * d.speed;
        if d.kind == 4 { fall.max(2.7 - ((FALL - 2.7) / d.speed + d.t + 1.6 - self.t).min(0.0) * 6.0) } else { fall }
    }
    fn worth(kind: u8) -> i16 {
        [1, 2, 2, 3, 5, -3][kind.min(5) as usize]
    }
    fn treat(d: &mut Draw, p: V3, kind: u8, t: f32, s: f32) {
        let at = At::full(p, t * 2.0, 0.0, 0.2, s);
        match kind {
            0 => {
                d.ball(&at, V3::default(), v(0.26, 0.26, 0.26), rgb(0xF25C8A));
                for k in [-1.0f32, 1.0] {
                    d.drum(&at, v(k * 0.36, 0.0, 0.0), if k < 0.0 { 0.2 } else { 0.04 }, if k < 0.0 { 0.04 } else { 0.2 }, 0.12, 7, true, rgb(0xFFD1DF));
                }
            }
            1 => {
                for i in 0..9 {
                    let (s, c) = (i as f32 / 9.0 * core::f32::consts::TAU).sin_cos();
                    d.ball(&at, v(c * 0.25, s * 0.25, 0.0), v(0.14, 0.14, 0.13), rgb(0xE0A468));
                    d.ball(&at, v(c * 0.25, s * 0.25, -0.05), v(0.125, 0.125, 0.11), rgb(0xFF9CC0));
                }
            }
            2 => {
                d.drum(&at, v(0.0, -0.05, 0.0), 0.06, 0.28, 0.24, 9, false, rgb(0xE5324F));
                d.drum(&at, v(0.0, 0.22, 0.0), 0.28, 0.08, 0.06, 9, false, rgb(0x5FAE4E));
            }
            3 => d.heart(&at, V3::default(), 0.36, 0.14, rgb(0xFF4D78)),
            4 => {
                for i in 0..5 {
                    let a = i as f32 / 5.0 * core::f32::consts::TAU;
                    d.drum(&At::full(at.at(v(-a.sin() * 0.16, a.cos() * 0.16, 0.0)), t * 2.0, 0.0, a + 0.2, s), v(0.0, 0.1, 0.0), 0.15, 0.0, 0.2, 5, false, GOLD);
                }
                d.ball(&at, V3::default(), v(0.2, 0.2, 0.13), rgb(0xFFE28A));
            }
            _ => {
                d.drum(&at, v(0.0, -0.1, 0.0), 0.0, 0.17, 0.3, 7, false, rgb(0xC4141F));
                d.drum(&at, v(0.0, 0.26, 0.0), 0.16, 0.03, 0.07, 7, false, rgb(0x3F8A3C));
            }
        }
    }
}
impl Game for TreatGame {
    fn step(&mut self, dt: f32, inp: Input) {
        self.t += dt;
        let press = inp.buttons & !self.held;
        self.held = inp.buttons;
        self.dizzy = (self.dizzy - dt).max(0.0);
        let play = self.t < TIME;
        // Both stand in front of the same rain, each on their own lane, and look at it from the same side.
        let push = if !play { 0.0 } else { inp.x * if self.dizzy > 0.0 { 0.35 } else { 1.0 } };
        self.vx += (push * 8.4 - self.vx) * ease(13.0, dt);
        self.x = (self.x + self.vx * dt).clamp(-W - 0.3, W + 0.3);
        self.walk += self.vx.abs() * dt * 2.2;
        if press & BTN_A != 0 && self.y <= 0.0 && play {
            self.vy = 8.6;
            self.fx |= FX_TAP;
        }
        self.vy -= 21.0 * dt;
        self.y += self.vy * dt;
        if self.y <= 0.0 {
            (self.y, self.vy) = (0.0, 0.0);
        }
        for i in 0..self.drops.len() {
            let q = &self.drops[i];
            if self.t < q.t || self.got[i] {
                continue;
            }
            let (y, kind, x) = (self.height(q), q.kind, q.x);
            if y < -0.5 || y > FALL + 1.0 {
                continue;
            }
            // The basket is over the head.
            let miss = y - (self.y + 1.75);
            if (x - self.x).abs() < 0.85 && miss.abs() < 0.5 && play {
                self.got[i] = true;
                if kind == 5 {
                    self.combo = 0;
                    self.dizzy = 1.0;
                    self.fx |= FX_HIT;
                } else {
                    self.combo = self.combo.saturating_add(1);
                    self.fx |= if self.combo % 8 == 0 { FX_GOOD } else { FX_LAND };
                }
                // Every eighth in a row is a bonus.
                let extra = if kind != 5 && self.combo % 8 == 0 { 3 } else { 0 };
                self.score = (self.score + TreatGame::worth(kind) + extra).max(0);
                self.pops.push(Pop { p: v(x, y, 0.0), t: 0.5, good: kind != 5 });
            } else if miss < -1.6 && kind != 5 && kind != 4 && play {
                self.got[i] = true;
                self.combo = 0;
            }
        }
        for p in &mut self.pops {
            p.t -= dt;
        }
        self.pops.retain(|p| p.t > 0.0);
        self.foe_to.0 += self.foe_vx * dt;
        self.foe_x = lerp(self.foe_x, self.foe_to.0.clamp(-W - 0.3, W + 0.3), ease(13.0, dt));
        self.foe_y = lerp(self.foe_y, self.foe_to.1, ease(16.0, dt));
    }
    fn draw(&self, d: &mut Draw) {
        let mut one = |x: f32, y: f32, z: f32, vx: f32, walk: f32, dizzy: bool, col: Col, full: i16| {
            d.shadow(v(x, 0.03, z), 0.95);
            let sway = if dizzy { (self.t * 14.0).sin() * 0.16 } else { -vx * 0.02 };
            let at = At::full(v(x, y + walk.sin().abs() * 0.08, z), core::f32::consts::PI - vx * 0.07, 0.0, sway, 1.0);
            d.bear(&at, col, 1.6);
            // The basket, fuller the more you have.
            d.drum(&at, v(0.0, 1.72, 0.0), 0.42, 0.62, 0.20, 12, false, rgb(0xB97B45));
            d.drum(&at, v(0.0, 1.93, 0.0), 0.66, 0.66, 0.04, 12, false, rgb(0xE0A468));
            for i in 0..(full / 8).clamp(0, 7) {
                let (s, c) = (i as f32 * 2.4).sin_cos();
                d.ball(&at, v(c * 0.3, 1.98 + (i % 2) as f32 * 0.1, s * 0.3), v(0.16, 0.16, 0.16), [rgb(0xF25C8A), rgb(0xFFD1DF), GOLD, rgb(0xE5324F)][i as usize % 4]);
            }
            if dizzy {
                for i in 0..4 {
                    let (s, c) = (self.t * 6.0 + i as f32 * 1.57).sin_cos();
                    d.ball(&at, v(c * 0.6, 1.5, s * 0.6), v(0.08, 0.08, 0.08), GOLD);
                }
            }
        };
        one(self.x, self.y, 0.0, self.vx, self.walk, self.dizzy > 0.0, RED, self.score);
        one(self.foe_x, self.foe_y, -GAP, self.foe_vx, self.foe_to.0 * 2.0, self.foe_dizzy, rgb(0x4E8FD8), self.foe_score);
        d.blob(v(self.x, 0.05, 0.0), 1.2, GOLD, 0.3);
        for (i, q) in self.drops.iter().enumerate() {
            let y = self.height(q);
            if self.t < q.t || self.got[i] && q.kind != 5 && y > 0.3 || y < 0.1 || y > FALL + 0.5 || self.t > TIME {
                continue;
            }
            if self.got[i] && q.kind == 5 {
                continue;
            }
            TreatGame::treat(d, v(q.x, y, 0.0), q.kind, self.t + q.t, 1.25);
            d.blob(v(q.x, 0.04, 0.0), 0.5, if q.kind == 5 { rgb(0xFF2A2A) } else { rgb(0x14060E) }, 0.45 * (1.0 - y / FALL).clamp(0.1, 1.0));
        }
        for p in &self.pops {
            let k = 1.0 - p.t / 0.5;
            for i in 0..8 {
                let (s, c) = (i as f32 / 8.0 * core::f32::consts::TAU).sin_cos();
                let q = p.p + v(c, s, 0.3) * (0.3 + k * 0.8);
                d.ball(&At::new(q, 0.0), V3::default(), v(1.0, 1.0, 1.0) * (0.11 * (1.0 - k)), if p.good { GOLD } else { rgb(0xFF5A3C) });
            }
        }
    }
    fn scene(&self, d: &mut Draw) {
        let up = v(0.0, -400.0, 0.0);
        for i in -9..9 {
            for j in -9..4 {
                let (x, z) = (i as f32 * 2.0, j as f32 * 2.0);
                let c = if (i + j) & 1 == 0 { rgb(0x8BC47A) } else { rgb(0x7DB96E) };
                d.quad(v(x, 0.0, z), v(x + 2.0, 0.0, z), v(x + 2.0, 0.0, z + 2.0), v(x, 0.0, z + 2.0), up, c);
            }
        }
        for (z, c) in [(0.0, rgb(0xF6C6D2)), (-GAP, rgb(0xC3D8F4))] {
            d.boxy(&At::new(v(0.0, 0.0, z), 0.0), V3::default(), v(W + 1.1, 0.02, 0.8), c);
        }
        // Lollipop trees, hills of ice cream and a house of gingerbread.
        let mut r = Rng::new(14);
        for i in 0..16 {
            let s = if i % 2 == 0 { 1.0 } else { -1.0 };
            let p = v(s * r.range(6.4, 11.0), 0.0, -2.0 - i as f32 * 0.9);
            let h = r.range(1.6, 3.2);
            let c = [rgb(0xF77FA3), rgb(0x8FD0F0), rgb(0xF9CF6B), rgb(0xC7A0F0)][i % 4];
            d.drum(&At::new(p, 0.0), v(0.0, h * 0.5, 0.0), 0.1, 0.1, h * 0.5, 6, false, SNOW);
            d.drum(&At::full(p + v(0.0, h + 0.6, 0.0), 0.0, 1.571, 0.0, 1.0), V3::default(), 0.85, 0.85, 0.14, 14, false, c);
            d.drum(&At::full(p + v(0.0, h + 0.6, 0.0), 0.0, 1.571, 0.0, 1.0), V3::default(), 0.48, 0.48, 0.17, 12, false, SNOW);
        }
        for (i, (x, z, s)) in [(-9.0f32, -19.0f32, 5.0f32), (8.0, -20.0, 6.0), (0.0, -23.0, 7.0)].into_iter().enumerate() {
            d.ball(&At::new(v(x, 0.0, z), i as f32), V3::default(), v(s, s * 0.8, s * 0.7), [rgb(0xF7B9CC), rgb(0xBFE3D2), rgb(0xFBE6C4)][i]);
            d.ball(&At::new(v(x, s * 0.84, z), 0.0), V3::default(), v(0.5, 0.5, 0.5), RED);
        }
        let h = At::new(v(-3.4, 0.0, -11.0), 0.3);
        d.boxy(&h, v(0.0, 1.1, 0.0), v(1.6, 1.1, 1.3), rgb(0xB9733F));
        for k in [-1.0f32, 1.0] {
            let p = h.at(v(k * 0.95, 2.75, 0.0));
            d.boxy(&At::full(p, 0.3, 0.0, -k * 0.75, 1.0), V3::default(), v(1.4, 0.12, 1.6), SNOW);
            d.boxy(&h, v(k * 0.95, 1.2, 1.32), v(0.32, 0.32, 0.03), rgb(0xFFE08A));
        }
        d.boxy(&h, v(0.0, 0.7, 1.32), v(0.34, 0.7, 0.04), rgb(0x8A3B4C));
        // Clouds the sweets fall out of.
        for i in 0..9 {
            let x = -8.0 + i as f32 * 2.0;
            let y = FALL + 0.9 + (i as f32 * 1.9).sin() * 0.3;
            d.ball(&At::new(v(x, y, -0.5), 0.0), V3::default(), v(1.5, 0.75, 0.9), rgb(0xFFEFF6));
            d.ball(&At::new(v(x + 0.9, y + 0.4, -0.9), 0.0), V3::default(), v(1.1, 0.7, 0.8), rgb(0xFBDCEA));
        }
    }
    fn camera(&self, aspect: f32) -> (V3, V3, f32) {
        let fov = 0.78f32;
        let far = ((W + 1.1) / (aspect * (fov * 0.5).tan())).clamp(17.0, 30.0);
        (v(0.0, 5.4 + far * 0.10, far), v(0.0, 5.0, 0.0), fov)
    }
    fn look(&self) -> Look {
        Look { top: rgb(0x6A4FA0), low: rgb(0xF9B9C8), fog: 0.006 }
    }
    fn pack(&self, w: &mut Wr) {
        w.f(self.x, 32.0);
        w.f(self.y, 32.0);
        w.f(self.vx, 32.0);
        w.u8((self.score & 255) as u8);
        w.u8((self.score >> 8) as u8);
        w.u8((self.dizzy > 0.0) as u8 | ((self.t >= TIME) as u8) << 1);
    }
    fn unpack(&mut self, r: &mut Rd) {
        self.foe_to = (r.f(32.0), r.f(32.0));
        self.foe_vx = r.f(32.0);
        let s = r.u8() as i16 | ((r.u8() & 3) as i16) << 8;
        let b = r.u8();
        self.foe_dizzy = b & 1 != 0;
        // After their time is up the count no longer changes.
        if !self.foe_done {
            self.foe_score = s;
            self.foe_done = b & 2 != 0;
        }
    }
    fn outcome(&self) -> Option<Outcome> {
        if self.t < TIME || !self.foe_done {
            return None;
        }
        Some(match self.score.cmp(&self.foe_score) {
            core::cmp::Ordering::Greater => Outcome::Win,
            core::cmp::Ordering::Less => Outcome::Lose,
            _ => Outcome::Draw,
        })
    }
    fn hud(&self) -> Hud {
        Hud { mine: self.score as f32, theirs: self.foe_score as f32, a: (TIME - self.t).max(0.0).ceil(), b: (self.combo % 8) as f32, c: 0.0 }
    }
    fn fx(&mut self) -> u8 {
        core::mem::take(&mut self.fx)
    }
    fn think(&self, level: f32) -> Input {
        let mut best = (f32::MAX, 0.0f32, 0u8, 0.0f32);
        let mut away = 0.0;
        for (i, q) in self.drops.iter().enumerate() {
            let y = self.height(q);
            if self.t < q.t || self.got[i] || y < 1.4 || y > FALL {
                continue;
            }
            if q.kind == 5 {
                if (q.x - self.x).abs() < 1.1 && y < 4.5 {
                    away = if self.x >= q.x { 1.0 } else { -1.0 };
                }
                continue;
            }
            // It overlooks some, fewer when it plays harder.
            if ((i * 37 + self.me * 11) % 100) as f32 > 55.0 + level * 45.0 {
                continue;
            }
            let w = y + (q.x - self.x).abs() * 0.5;
            if w < best.0 {
                best = (w, q.x, q.kind, y);
            }
        }
        let d = if best.0 < f32::MAX { best.1 - self.x } else { -self.x * 0.3 };
        let x = if away != 0.0 && level > 0.2 { away } else { (d * 2.2).clamp(-1.0, 1.0) * (0.7 + level * 0.3) };
        Input { x, y: 0.0, buttons: if best.2 == 4 && best.3 < 4.0 && d.abs() < 0.7 && self.held == 0 { BTN_A } else { 0 } }
    }
}
