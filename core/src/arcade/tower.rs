//! Stack Tower: take turns dropping a block. What hangs over is cut off. Miss the tower and you lose.
use super::*;

const HI: f32 = 0.62;
const START: f32 = 4.2;
const SWING: f32 = 5.4;
const PATIENCE: f32 = 9.0;

#[derive(Clone, Copy, Default)]
struct Block {
    x: f32,
    z: f32,
    w: f32,
    d: f32,
}
struct Bit {
    p: V3,
    h: V3,
    vel: V3,
    t: f32,
    col: Col,
}
pub struct TowerGame {
    me: usize,
    first: usize,
    t: f32,
    clock: f32,
    pile: Vec<Block>,
    off: f32,
    foe_off: f32,
    foe_off_to: f32,
    lost: u8,
    bits: Vec<Bit>,
    streak: u8,
    glow: f32,
    cam: f32,
    held: u8,
    fx: u8,
}

fn tone(i: usize) -> Col {
    const C: [Col; 6] = [rgb(0x8A2348), rgb(0xD62448), rgb(0xF2728C), rgb(0xF6B59B), rgb(0xF0B95A), rgb(0xC25478)];
    let k = i as f32 * 0.34;
    mix(C[k as usize % 6], C[(k as usize + 1) % 6], k.fract())
}

impl TowerGame {
    pub fn new(me: usize, seed: u32) -> TowerGame {
        TowerGame {
            me, first: seed as usize & 1, t: 0.0, clock: 0.0, pile: vec![Block { x: 0.0, z: 0.0, w: START, d: START }], off: -SWING, foe_off: -SWING,
            foe_off_to: -SWING, lost: 0, bits: Vec::new(), streak: 0, glow: 0.0, cam: 0.0, held: 0, fx: 0,
        }
    }
    /// Whose go it is: 0 or 1.
    fn turn_of(&self) -> usize {
        (self.first + self.pile.len() - 1) % 2
    }
    fn along_x(&self) -> bool {
        self.pile.len() % 2 == 0
    }
    fn swing(&self) -> f32 {
        let speed = 1.25 + (self.pile.len() as f32 * 0.035).min(1.25);
        -SWING * (self.clock * speed).cos()
    }
    fn cut(&mut self, p: V3, h: V3, vel: V3) {
        let col = tone(self.pile.len());
        self.bits.push(Bit { p, h, vel, t: 1.6, col });
    }
    fn drop(&mut self, off: f32) {
        let top = *self.pile.last().unwrap_or(&Block::default());
        let ax = self.along_x();
        let size = if ax { top.w } else { top.d };
        let y = self.pile.len() as f32 * HI;
        let over = size - off.abs();
        if over <= 0.0 {
            let p = if ax { v(top.x + off, y, top.z) } else { v(top.x, y, top.z + off) };
            self.cut(p, v(top.w * 0.5, HI * 0.5, top.d * 0.5), V3::default());
            self.lost = 1;
            self.fx |= FX_HIT;
            return;
        }
        let mut b = top;
        if off.abs() < 0.16 {
            // Spot on. Three in a row and the block grows back a little.
            self.streak += 1;
            self.glow = 0.5;
            self.fx |= FX_GOOD;
            if self.streak >= 3 {
                b.w = (b.w + 0.3).min(START);
                b.d = (b.d + 0.3).min(START);
            }
        } else {
            self.streak = 0;
            self.fx |= FX_LAND;
            let side = off.signum();
            if ax {
                b.w = over;
                b.x = top.x + off * 0.5;
                self.cut(v(top.x + side * (size * 0.5 + off.abs() * 0.5), y, top.z), v(off.abs() * 0.5, HI * 0.5, top.d * 0.5), v(side * 2.0, 0.0, 0.0));
            } else {
                b.d = over;
                b.z = top.z + off * 0.5;
                self.cut(v(top.x, y, top.z + side * (size * 0.5 + off.abs() * 0.5)), v(top.w * 0.5, HI * 0.5, off.abs() * 0.5), v(0.0, 0.0, side * 2.0));
            }
        }
        self.pile.push(b);
        self.clock = 0.0;
    }
}

impl Game for TowerGame {
    fn step(&mut self, dt: f32, inp: Input) {
        self.t += dt;
        let press = inp.buttons & !self.held;
        self.held = inp.buttons;
        self.glow = (self.glow - dt).max(0.0);
        if self.lost == 0 {
            self.clock += dt;
            if self.turn_of() == self.me {
                self.off = self.swing();
                if press & BTN_A != 0 && self.clock > 0.15 || self.clock > PATIENCE {
                    self.drop(self.off);
                    self.foe_off_to = -SWING;
                    self.foe_off = -SWING;
                }
            } else {
                self.off = -SWING;
                self.foe_off = lerp(self.foe_off, self.foe_off_to, ease(16.0, dt));
            }
        }
        for b in &mut self.bits {
            b.vel.y -= 16.0 * dt;
            b.p = b.p + b.vel * dt;
            b.t -= dt;
        }
        self.bits.retain(|b| b.t > 0.0);
        self.cam = lerp(self.cam, self.pile.len() as f32 * HI, ease(4.0, dt));
    }
    fn draw(&self, d: &mut Draw) {
        let n = self.pile.len();
        for i in n.saturating_sub(26)..n {
            let b = self.pile[i];
            let hot = if i == n - 1 && self.glow > 0.0 { self.glow } else { 0.0 };
            d.boxy(&At::new(v(b.x, i as f32 * HI, b.z), 0.0), V3::default(), v(b.w * 0.5, HI * 0.5, b.d * 0.5), mix(tone(i), CREAM, hot));
        }
        if self.glow > 0.0 {
            let b = self.pile[n - 1];
            d.blob(v(b.x, (n as f32 - 0.48) * HI, b.z), 1.0 + b.w.max(b.d) * (1.4 - self.glow), GOLD, self.glow);
        }
        if self.lost == 0 {
            let b = self.pile[n - 1];
            let off = if self.turn_of() == self.me { self.off } else { self.foe_off };
            let p = if self.along_x() { v(b.x + off, n as f32 * HI, b.z) } else { v(b.x, n as f32 * HI, b.z + off) };
            d.boxy(&At::new(p, 0.0), V3::default(), v(b.w * 0.5, HI * 0.5, b.d * 0.5), tone(n));
            let who = At::new(p + v(0.0, HI * 0.5, 0.0), 2.4);
            d.bear(&who, if self.turn_of() == self.me { RED } else { rgb(0x4E8FD8) }, (self.t * 6.0).sin() * 0.3);
        }
        for b in &self.bits {
            d.boxy(&At::full(b.p, 0.0, b.vel.z * (1.6 - b.t) * 0.4, -b.vel.x * (1.6 - b.t) * 0.4, 1.0), V3::default(), b.h, b.col);
        }
    }
    fn scene(&self, d: &mut Draw) {
        d.drum(&At::new(v(0.0, -HI * 0.5 - 0.5, 0.0), 0.4), V3::default(), 4.4, 4.0, 0.5, 14, false, CREAM);
        d.drum(&At::new(v(0.0, -HI * 0.5 - 3.6, 0.0), 0.4), V3::default(), 1.0, 4.0, 2.6, 10, false, rgb(0x6E3A5E));
        let mut rng = Rng::new(5);
        for i in 0..70 {
            let a = rng.range(0.0, 6.28);
            let r = rng.range(13.0, 26.0);
            let at = At::full(v(a.cos() * r, rng.range(-12.0, 46.0), a.sin() * r), a, 0.0, 0.0, rng.range(0.5, 1.5));
            if i % 4 == 0 {
                d.heart(&at, V3::default(), 0.8, 0.35, rgb(0xC25478));
            } else {
                for k in 0..3 {
                    d.ball(&at, v(k as f32 * 1.1 - 1.1, (k % 2) as f32 * 0.4, 0.0), v(1.0, 0.65, 0.7), rgb(0xE7A7B8));
                }
            }
        }
    }
    fn camera(&self, aspect: f32) -> (V3, V3, f32) {
        let fov = 0.62f32;
        let far = (6.4 / (aspect * (fov * 0.5).tan())).clamp(20.0, 48.0);
        let y = self.cam - 1.6;
        (v(far * 0.58, y + far * 0.56, far * 0.58), v(0.0, y, 0.0), fov)
    }
    fn look(&self) -> Look {
        let k = (self.pile.len() as f32 / 50.0).min(1.0);
        Look { top: mix(rgb(0x7A3A78), rgb(0x120B30), k), low: mix(rgb(0xF4A48F), rgb(0x6A2F74), k), fog: 0.012 }
    }
    fn pack(&self, w: &mut Wr) {
        w.u16(self.pile.len() as u16);
        w.f(self.off, 32.0);
        w.u8(self.lost);
        w.u8((self.glow > 0.0) as u8);
        let b = self.pile[self.pile.len() - 1];
        for x in [b.x, b.z, b.w, b.d] {
            w.f(x, 32.0);
        }
    }
    fn unpack(&mut self, r: &mut Rd) {
        let n = r.u16() as usize;
        self.foe_off_to = r.f(32.0);
        let lost = r.u8() != 0;
        let perfect = r.u8() != 0;
        let b = Block { x: r.f(32.0), z: r.f(32.0), w: r.f(32.0).max(0.05), d: r.f(32.0).max(0.05) };
        // Only the one whose go it was can add the next block.
        if n == self.pile.len() + 1 && self.turn_of() != self.me && self.lost == 0 {
            let top = self.pile[self.pile.len() - 1];
            let (dx, dz) = (b.x - top.x, b.z - top.z);
            let y = self.pile.len() as f32 * HI;
            if !perfect && self.along_x() && top.w - b.w > 0.02 {
                let w = top.w - b.w;
                self.cut(v(top.x + dx.signum() * (top.w * 0.5 + w * 0.5), y, top.z), v(w * 0.5, HI * 0.5, top.d * 0.5), v(dx.signum() * 2.0, 0.0, 0.0));
            } else if !perfect && top.d - b.d > 0.02 {
                let w = top.d - b.d;
                self.cut(v(top.x, y, top.z + dz.signum() * (top.d * 0.5 + w * 0.5)), v(top.w * 0.5, HI * 0.5, w * 0.5), v(0.0, 0.0, dz.signum() * 2.0));
            }
            self.glow = if perfect { 0.5 } else { 0.0 };
            self.pile.push(b);
            self.clock = 0.0;
            self.fx |= FX_LAND;
        }
        if lost && self.lost == 0 {
            let top = self.pile[self.pile.len() - 1];
            let y = self.pile.len() as f32 * HI;
            let p = if self.along_x() { v(top.x + self.foe_off, y, top.z) } else { v(top.x, y, top.z + self.foe_off) };
            self.cut(p, v(top.w * 0.5, HI * 0.5, top.d * 0.5), V3::default());
            self.lost = 2;
        }
    }
    fn outcome(&self) -> Option<Outcome> {
        match self.lost {
            0 => None,
            1 => Some(Outcome::Lose),
            _ => Some(Outcome::Win),
        }
    }
    fn hud(&self) -> Hud {
        let n = (self.pile.len() - 1) as f32;
        Hud { mine: n, theirs: n, a: (self.turn_of() == self.me && self.lost == 0) as u8 as f32, b: (PATIENCE - self.clock).max(0.0), c: 0.0 }
    }
    fn fx(&mut self) -> u8 {
        core::mem::take(&mut self.fx)
    }
    fn think(&self, level: f32) -> Input {
        // A steady hand with a small, changing error, so it can be beaten.
        let wobble = ((self.pile.len() * 7919 % 97) as f32 / 97.0 - 0.5) * (1.15 - level * 0.75);
        let near = (self.off - wobble).abs() < 0.13;
        let go = self.turn_of() == self.me && self.clock > 0.7 + (self.pile.len() % 3) as f32 * 0.4 && near;
        Input { x: 0.0, y: 0.0, buttons: if go { BTN_A } else { 0 } }
    }
}
