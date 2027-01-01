//! Heart Hockey: an air table with glowing edges. First to five. Whoever has the puck on their half moves it.
use super::*;

const W: f32 = 4.0;
const H: f32 = 7.0;
const GOAL: f32 = 1.85;
const PUCK: f32 = 0.42;
const MALLET: f32 = 0.60;
const FULL: u8 = 5;
const TOP: f32 = 17.0;

pub struct PuckGame {
    me: usize,
    t: f32,
    p: V3,
    vel: V3,
    foe: V3,
    foe_to: V3,
    foe_vel: V3,
    puck: V3,
    roll: V3,
    /// The puck is mine to move, and how often that changed.
    mine: bool,
    turn: u8,
    /// Goals against me: I see the puck go in on my side, so I count them. The other phone counts its own.
    lost: u8,
    won: u8,
    wait: f32,
    /// For how long the puck has been on one side.
    lazy: f32,
    spark: f32,
    at: V3,
    cheer: f32,
    held: u8,
    fx: u8,
}
impl PuckGame {
    pub fn new(me: usize, _seed: u32) -> PuckGame {
        let s = if me == 0 { 1.0 } else { -1.0 };
        PuckGame {
            me, t: 0.0, p: v(0.0, 0.0, s * 5.2), vel: V3::default(), foe: v(0.0, 0.0, -s * 5.2), foe_to: v(0.0, 0.0, -s * 5.2), foe_vel: V3::default(),
            puck: v(0.0, 0.0, 1.6), roll: V3::default(), mine: me == 0, turn: 0, lost: 0, won: 0, wait: 0.5, lazy: 0.0, spark: 0.0, at: V3::default(), cheer: 0.0, held: 0, fx: 0,
        }
    }
    fn side(&self) -> f32 {
        if self.me == 0 { 1.0 } else { -1.0 }
    }
    fn over(&self) -> bool {
        self.lost >= FULL || self.won >= FULL
    }
    fn flash(&mut self) {
        self.spark = 0.25;
        self.at = self.puck;
    }
}
impl Game for PuckGame {
    fn step(&mut self, dt: f32, inp: Input) {
        self.t += dt;
        self.held = inp.buttons;
        self.spark = (self.spark - dt).max(0.0);
        self.cheer = (self.cheer - dt).max(0.0);
        self.wait = (self.wait - dt).max(0.0);
        let s = self.side();
        let fast = if inp.buttons & BTN_A != 0 { 13.5 } else { 9.0 };
        let push = if self.over() { V3::default() } else { v(inp.x * s, 0.0, inp.y * s) * fast };
        self.vel = self.vel.lerp(push, ease(16.0, dt));
        let was = self.p;
        self.p = self.p + self.vel * dt;
        self.p.x = self.p.x.clamp(-W + MALLET, W - MALLET);
        self.p.z = (self.p.z * s).clamp(MALLET * 0.9, H - MALLET) * s;
        self.vel = (self.p - was) * (1.0 / dt);
        self.foe_to = self.foe_to + self.foe_vel * dt;
        self.foe = self.foe.lerp(self.foe_to, ease(16.0, dt));
        if self.over() || self.wait > 0.0 {
            return;
        }
        // It glides, and bounces off the edges.
        self.roll = self.roll * (1.0 - 0.16 * dt);
        self.puck = self.puck + self.roll * dt;
        if self.puck.x.abs() > W - PUCK {
            self.puck.x = (W - PUCK).copysign(self.puck.x);
            self.roll.x = -self.roll.x.abs().copysign(self.puck.x) * 0.94;
            self.flash();
            self.fx |= FX_LAND;
        }
        let in_goal = self.puck.x.abs() < GOAL - PUCK * 0.4;
        if self.puck.z.abs() > H - PUCK && !in_goal {
            self.puck.z = (H - PUCK).copysign(self.puck.z);
            self.roll.z = -self.roll.z.abs().copysign(self.puck.z) * 0.94;
            self.flash();
            self.fx |= FX_LAND;
        }
        if !self.mine {
            self.puck.z = self.puck.z.clamp(-H - 1.0, H + 1.0);
            return;
        }
        let d = self.puck - self.p;
        let l = d.flat();
        if l < PUCK + MALLET {
            let n = if l > 0.01 { v(d.x / l, 0.0, d.z / l) } else { v(0.0, 0.0, -s) };
            self.puck = self.p + n * (PUCK + MALLET + 0.01);
            self.puck.x = self.puck.x.clamp(-W + PUCK, W - PUCK);
            let hit = (self.vel - self.roll).dot(n);
            if hit > 0.0 {
                self.roll = self.roll + n * (hit * 1.75 + 0.6);
                // The longer a match takes, the faster the puck may go.
                let (f, top) = (self.roll.flat(), TOP + (self.t * 0.06).min(8.0));
                if f > top {
                    self.roll = self.roll * (top / f);
                }
                self.flash();
                self.fx |= FX_TAP;
            }
        }
        // A puck that lies still in the corner is nudged to where it can be reached.
        self.lazy += dt;
        if self.lazy > 6.0 && self.roll.flat() < 1.5 {
            let to = v(0.0, 0.0, s * 3.2) - self.puck;
            self.roll = self.roll + to.norm() * (3.0 * dt);
        }
        if self.puck.z * s > H + PUCK {
            self.lost = (self.lost + 1).min(FULL);
            // Who let it in, serves.
            (self.puck, self.roll, self.wait, self.lazy, self.cheer) = (v(0.0, 0.0, s * 2.6), V3::default(), 1.0, 0.0, 1.2);
            self.fx |= FX_HIT;
        } else if self.puck.z * s < -0.05 {
            // Over the middle: now it is the other phone's.
            self.mine = false;
            self.turn = self.turn.wrapping_add(1);
            self.lazy = 0.0;
        }
    }
    fn draw(&self, d: &mut Draw) {
        let mut mallet = |p: V3, col: Col, quick: bool| {
            let at = At::new(p, 0.0);
            d.shadow(p + v(0.0, 0.02, 0.0), MALLET * 1.35);
            d.drum(&at, v(0.0, 0.14, 0.0), MALLET, MALLET * 0.94, 0.13, 20, false, col);
            d.drum(&at, v(0.0, 0.29, 0.0), MALLET * 0.7, MALLET * 0.62, 0.05, 18, false, mix(col, rgb(0xFFFFFF), 0.35));
            d.ball(&at, v(0.0, 0.52, 0.0), v(0.27, 0.27, 0.27), col);
            if quick {
                d.blob(p + v(0.0, 0.03, 0.0), MALLET * 1.9, GOLD, 0.45);
            }
        };
        mallet(self.p, RED, self.held & BTN_A != 0);
        mallet(self.foe, rgb(0x4E8FD8), false);
        // The puck is a heart, and glows when it is fast.
        let f = (self.roll.flat() / TOP).min(1.0);
        d.blob(self.puck + v(0.0, 0.03, 0.0), 0.8 + f * 0.7, rgb(0xFF8FB0), 0.35 + f * 0.4);
        let s = if self.wait > 0.0 { 1.0 + (self.t * 9.0).sin() * 0.12 } else { 1.0 };
        d.drum(&At::new(self.puck, 0.0), v(0.0, 0.08, 0.0), PUCK * s, PUCK * s, 0.07, 18, false, rgb(0xFFE3EA));
        d.heart(&At::full(self.puck + v(0.0, 0.17, 0.0), if self.me == 0 { 0.0 } else { core::f32::consts::PI }, -1.571, 0.0, s), V3::default(), 0.30, 0.05, rgb(0xF03A66));
        for i in 1..6 {
            let k = i as f32;
            d.blob(self.puck - self.roll * (k * 0.02) + v(0.0, 0.025, 0.0), 0.5 - k * 0.06, rgb(0xFF8FB0), f * (0.4 - k * 0.06));
        }
        if self.spark > 0.0 {
            let k = 1.0 - self.spark / 0.25;
            for i in 0..8 {
                let a = i as f32 / 8.0 * core::f32::consts::TAU;
                d.boxy(&At::new(self.at + v(a.cos(), 0.25, a.sin()) * (0.35 + k * 0.7), a), V3::default(), v(1.0, 1.0, 1.0) * (0.09 * (1.0 - k)), GOLD);
            }
        }
        if self.cheer > 0.0 {
            let k = 1.2 - self.cheer;
            for i in 0..26 {
                let a = i as f32 * 2.4;
                let q = v(a.cos() * (1.0 + k * 2.6), 0.5 + k * 3.4 - k * k * 3.4 + (i % 5) as f32 * 0.25, a.sin() * (1.0 + k * 2.6));
                d.boxy(&At::full(q, a + k * 5.0, k * 7.0, 0.0, 1.0), V3::default(), v(0.11, 0.02, 0.08), [RED, GOLD, rgb(0x7BD3F0), SNOW][i % 4]);
            }
        }
        // The score in little lights along the edge: mine on my right, theirs on my left.
        let s = self.side();
        for i in 0..FULL {
            for (k, n, col) in [(1.0, self.won, RED), (-1.0, self.lost, rgb(0x4E8FD8))] {
                let on = i < n;
                d.ball(&At::new(v(k * s * (W + 0.42), 0.42, s * (3.0 - i as f32)), 0.0), V3::default(), v(0.15, 0.15, 0.15), if on { mix(col, rgb(0xFFFFFF), 0.3) } else { rgb(0x4A3358) });
            }
        }
    }
    fn scene(&self, d: &mut Draw) {
        let up = v(0.0, -400.0, 0.0);
        let flat = |d: &mut Draw, a: (f32, f32), b: (f32, f32), y: f32, c: Col| d.quad(v(a.0, y, a.1), v(b.0, y, a.1), v(b.0, y, b.1), v(a.0, y, b.1), up, c);
        for i in -8..8 {
            for j in -9..9 {
                let (x, z) = (i as f32 * 3.0, j as f32 * 3.0);
                flat(d, (x, z), (x + 3.0, z + 3.0), -2.2, if (i + j) & 1 == 0 { rgb(0x3A1F4C) } else { rgb(0x442659) });
            }
        }
        // The table: half rose, half blue, with a line and a heart in the middle.
        for i in -4..4 {
            for j in -7..7 {
                let (x, z) = (i as f32, j as f32);
                let base = if (j >= 0) == (self.me == 0) { rgb(0x6E2C58) } else { rgb(0x2F3F7C) };
                flat(d, (x, z), (x + 1.0, z + 1.0), 0.0, mix(base, rgb(0xFFFFFF), if (i + j) & 1 == 0 { 0.05 } else { 0.0 }));
            }
        }
        flat(d, (-W, -0.05), (W, 0.05), 0.006, rgb(0xFFD9E4));
        for i in 0..40 {
            let p = |i: usize, r: f32| {
                let (s, c) = (i as f32 / 40.0 * core::f32::consts::TAU).sin_cos();
                v(c * r, 0.006, s * r)
            };
            d.quad(p(i, 1.45), p(i + 1, 1.45), p(i + 1, 1.55), p(i, 1.55), up, rgb(0xFFD9E4));
        }
        let t = At::new(V3::default(), 0.0);
        for k in [-1.0f32, 1.0] {
            let col = if (k > 0.0) == (self.me == 0) { rgb(0xFF6F94) } else { rgb(0x6FB4FF) };
            d.boxy(&t, v(k * (W + 0.28), -0.3, 0.0), v(0.28, 0.62, H + 0.56), rgb(0x5A2A55));
            d.boxy(&t, v(k * (W + 0.03), 0.22, 0.0), v(0.04, 0.05, H), rgb(0xFFB8CC));
            for s in [-1.0f32, 1.0] {
                let half = (W - GOAL) * 0.5;
                d.boxy(&t, v(s * (GOAL + half), -0.3, k * (H + 0.28)), v(half, 0.62, 0.28), rgb(0x5A2A55));
                d.boxy(&t, v(s * (GOAL + half), 0.22, k * (H + 0.03)), v(half, 0.05, 0.04), col);
                d.drum(&At::new(v(s * 3.5, -1.3, k * 6.3), 0.0), V3::default(), 0.3, 0.22, 0.9, 8, false, rgb(0x3B2148));
                d.ball(&t, v(s * GOAL, 0.38, k * (H + 0.28)), v(0.2, 0.2, 0.2), GOLD);
            }
            flat(d, (-GOAL, k * H), (GOAL, k * (H + 0.6)), -0.25, rgb(0x1C0E26));
        }
        // Prizes and lamps around it.
        let mut r = Rng::new(8);
        for i in 0..14 {
            let s = if i % 2 == 0 { 1.0 } else { -1.0 };
            let p = v(s * r.range(6.6, 9.5), -2.2, -12.0 + i as f32 * 1.8);
            let c = [RED, rgb(0x6FB4FF), GOLD, rgb(0xB98CF0)][i % 4];
            d.boxy(&At::new(p, 0.0), v(0.0, 1.1, 0.0), v(0.7, 1.1, 0.6), mix(c, rgb(0x2A1438), 0.45));
            d.boxy(&At::new(p, 0.0), v(-s * 0.72, 1.5, 0.0), v(0.03, 0.4, 0.42), mix(c, rgb(0xFFFFFF), 0.5));
            d.heart(&At::new(p + v(0.0, 2.7, 0.0), s * 1.2), V3::default(), 0.36, 0.14, c);
        }
    }
    fn camera(&self, aspect: f32) -> (V3, V3, f32) {
        let s = self.side();
        let fov = 0.70f32;
        let far = ((W + 1.0) / (aspect * (fov * 0.5).tan())).clamp(21.0, 32.0);
        (v(0.0, far * 0.88, s * far * 0.44), v(0.0, 0.0, s * 0.4), fov)
    }
    fn look(&self) -> Look {
        Look { top: rgb(0x1E1030), low: rgb(0x4A2A63), fog: 0.006 }
    }
    fn pack(&self, w: &mut Wr) {
        for x in [self.p.x, self.p.z, self.vel.x, self.vel.z, self.puck.x, self.puck.z, self.roll.x, self.roll.z] {
            w.f(x.clamp(-31.0, 31.0), 32.0);
        }
        w.u8(self.lost | (self.mine as u8) << 3);
        w.u8(self.turn);
    }
    fn unpack(&mut self, r: &mut Rd) {
        self.foe_to = v(r.f(32.0), 0.0, r.f(32.0));
        self.foe_vel = v(r.f(32.0), 0.0, r.f(32.0));
        let puck = v(r.f(32.0).clamp(-W, W), 0.0, r.f(32.0).clamp(-H - 1.0, H + 1.0));
        let roll = v(r.f(32.0), 0.0, r.f(32.0));
        let b = r.u8();
        let turn = r.u8();
        let won = (b & 7).min(FULL);
        if won > self.won {
            self.won = won;
            self.cheer = 1.2;
            self.fx |= FX_GOOD;
            self.wait = 0.9;
            self.puck = puck;
        }
        let theirs = b & 8 != 0;
        let ahead = turn.wrapping_sub(self.turn) as i8;
        if !self.mine && theirs && ahead >= 0 {
            // Theirs to move: I follow.
            self.turn = turn;
            self.roll = roll;
            self.puck = if (self.puck - puck).flat() > 2.5 { puck } else { self.puck.lerp(puck, 0.55) };
        } else if !self.mine && !theirs && ahead > 0 {
            // It came over the middle to me.
            (self.mine, self.turn, self.puck, self.roll, self.lazy) = (true, turn, puck, roll, 0.0);
        }
    }
    fn outcome(&self) -> Option<Outcome> {
        match (self.lost >= FULL, self.won >= FULL) {
            (true, true) => Some(Outcome::Draw),
            (true, _) => Some(Outcome::Lose),
            (_, true) => Some(Outcome::Win),
            _ => None,
        }
    }
    fn hud(&self) -> Hud {
        Hud { mine: self.won as f32, theirs: self.lost as f32, a: 0.0, b: 0.0, c: 0.0 }
    }
    fn fx(&mut self) -> u8 {
        core::mem::take(&mut self.fx)
    }
    fn think(&self, level: f32) -> Input {
        let s = self.side();
        let on_mine = self.puck.z * s > 0.0;
        let coming = self.roll.z * s > 0.5;
        // It aims a little beside the puck, more so when it is easy.
        let miss = ((self.t * 1.3 + s).sin() + (self.t * 0.47).cos() * 0.6) * (1.5 - level * 0.8);
        let behind = self.puck.z * s + 0.2 < self.p.z * s;
        let (to, hit) = if on_mine && behind && self.wait <= 0.0 && (!coming || self.puck.z * s > 2.5) {
            (self.puck + v(miss * 0.45, 0.0, 0.0), true)
        } else if on_mine && !behind {
            // Get back behind it, round the side.
            (v(self.puck.x + if self.puck.x > 0.0 { -1.4 } else { 1.4 }, 0.0, s * (H - 0.8)), false)
        } else {
            (v((self.puck.x * (0.45 + level * 0.3) + miss).clamp(-2.4, 2.4), 0.0, s * 5.5), false)
        };
        let d = to - self.p;
        let g = if hit { d.norm() * 1.0f32.min(0.55 + level * 0.45) } else { d * (0.9 / 1.0f32.max(d.flat())) };
        Input { x: g.x * s, y: g.z * s, buttons: if hit && level > 0.35 && (self.t * 0.8).fract() < 0.5 { BTN_A } else { 0 } }
    }
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn a_match_moves_on() {
        let (mut a, mut b) = (PuckGame::new(0, 1), PuckGame::new(1, 1));
        for i in 0..60 * 120 {
            let (x, y) = (a.think(0.9), b.think(0.4));
            a.step(STEP, x);
            b.step(STEP, y);
            if i % 4 == 0 {
                let mut w = Vec::new();
                a.pack(&mut Wr(&mut w));
                b.unpack(&mut Rd(&w));
                w.clear();
                b.pack(&mut Wr(&mut w));
                a.unpack(&mut Rd(&w));
            }
            assert!(!(a.mine && b.mine), "both move the puck");
        }
        assert!(a.won + a.lost > 3, "{}:{}", a.won, a.lost);
    }
}
