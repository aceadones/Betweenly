//! Sky Hop: bounce up the floating islands. First to the heart at the top wins.
use super::*;

const COUNT: usize = 52;
const GRAV: f32 = -27.0;
const HOP: f32 = 13.2;
const WIDE: f32 = 5.6;

#[derive(Clone, Copy, PartialEq)]
enum Kind {
    Plain,
    Slide,
    Crumble,
    Spring,
}
struct Isle {
    x: f32,
    y: f32,
    r: f32,
    kind: Kind,
    gone: f32,
    push: f32,
}
pub struct HopGame {
    t: f32,
    isles: Vec<Isle>,
    p: V3,
    vel: V3,
    foe: V3,
    foe_to: V3,
    foe_vy: f32,
    best: usize,
    foe_best: u8,
    extra: bool,
    stun: f32,
    cam: f32,
    time: u16,
    foe_time: u16,
    held: u8,
    fx: u8,
    face: f32,
}

impl HopGame {
    pub fn new(me: usize, seed: u32) -> HopGame {
        let mut rng = Rng::new(seed);
        let mut isles = vec![Isle { x: 0.0, y: 0.0, r: 4.6, kind: Kind::Plain, gone: 0.0, push: 0.0 }];
        let mut y = 0.0;
        let mut x = 0.0f32;
        for i in 1..COUNT {
            let hard = i as f32 / COUNT as f32;
            y += rng.range(1.9, 2.35 + hard * 0.35);
            let dx = rng.range(1.6, 3.8) * if rng.f() < 0.5 { -1.0 } else { 1.0 };
            x = if (x + dx).abs() > WIDE - 1.2 { x - dx } else { x + dx };
            let q = rng.f();
            let kind = if i % 13 == 7 {
                Kind::Spring
            } else if i > 5 && q < 0.16 + hard * 0.22 {
                Kind::Slide
            } else if i > 9 && q > 0.86 - hard * 0.12 {
                Kind::Crumble
            } else {
                Kind::Plain
            };
            let last = i == COUNT - 1;
            isles.push(Isle { x: if last { 0.0 } else { x }, y, r: if last { 2.6 } else { 1.35 - hard * 0.3 }, kind: if last { Kind::Plain } else { kind }, gone: 0.0, push: 0.0 });
        }
        let s = if me == 0 { -1.6 } else { 1.6 };
        HopGame {
            t: 0.0, isles, p: v(s, 0.0, 0.0), vel: V3::default(), foe: v(-s, 0.0, 0.0), foe_to: v(-s, 0.0, 0.0), foe_vy: 0.0, best: 0, foe_best: 0,
            extra: true, stun: 0.0, cam: 3.0, time: 0, foe_time: 0, held: 0, fx: 0, face: 0.0,
        }
    }
    fn at(&self, i: usize) -> f32 {
        let s = &self.isles[i];
        s.x + if s.kind == Kind::Slide { (self.t * 1.3 + i as f32).sin() * 1.5 } else { 0.0 }
    }
}

impl Game for HopGame {
    fn step(&mut self, dt: f32, inp: Input) {
        self.t += dt;
        let press = inp.buttons & !self.held;
        self.held = inp.buttons;
        self.stun = (self.stun - dt).max(0.0);
        for s in &mut self.isles {
            s.gone = (s.gone - dt).max(0.0);
            s.push *= 1.0 - ease(8.0, dt);
        }
        if self.time == 0 {
            self.vel.x += (inp.x * 8.6 - self.vel.x) * ease(9.0, dt);
            if self.stun > 0.0 {
                self.vel.x = 0.0;
            }
            self.vel.y += GRAV * dt;
            // One little extra hop in the air. Good timing beats luck.
            if press & BTN_A != 0 && self.extra && self.stun <= 0.0 {
                self.extra = false;
                self.vel.y = self.vel.y.max(8.6);
                self.fx |= FX_TAP;
            }
            let before = self.p.y;
            self.p = self.p + self.vel * dt;
            if self.p.x > WIDE + 0.6 {
                self.p.x = -WIDE - 0.6;
            }
            if self.p.x < -WIDE - 0.6 {
                self.p.x = WIDE + 0.6;
            }
            if self.vel.y < 0.0 {
                for i in 0..COUNT {
                    let x = self.at(i);
                    let s = &mut self.isles[i];
                    if s.gone <= 0.0 && before >= s.y - 0.02 && self.p.y <= s.y && (self.p.x - x).abs() < s.r + 0.28 {
                        self.p.y = s.y;
                        self.vel.y = if s.kind == Kind::Spring { 23.0 } else { HOP };
                        self.extra = true;
                        s.push = 1.0;
                        if s.kind == Kind::Crumble {
                            s.gone = 2.6;
                        }
                        self.best = self.best.max(i);
                        self.fx |= if s.kind == Kind::Spring { FX_GOOD } else { FX_LAND };
                        if i == COUNT - 1 {
                            self.time = ((self.t * 100.0) as u16).max(1);
                            self.fx |= FX_GOOD;
                        }
                        break;
                    }
                }
            }
            if self.p.y < self.isles[self.best].y - 9.0 {
                let i = self.best.saturating_sub(3);
                self.isles[i].gone = 0.0;
                self.p = v(self.at(i), self.isles[i].y + 2.5, 0.0);
                self.vel = V3::default();
                self.best = i;
                self.stun = 0.7;
                self.fx |= FX_HIT;
            }
        } else {
            self.p = v(0.0, self.isles[COUNT - 1].y + (self.t * 7.0).sin().abs() * 0.8, 0.0);
        }
        self.face = lerp(self.face, inp.x, ease(8.0, dt));
        self.foe_to.y += self.foe_vy * dt;
        self.foe_vy += GRAV * dt * 0.6;
        self.foe = if (self.foe_to.x - self.foe.x).abs() > 6.0 { self.foe_to } else { self.foe.lerp(self.foe_to, ease(14.0, dt)) };
        let aim = self.p.y.max(self.isles[self.best].y - 1.0) + 2.6;
        self.cam = lerp(self.cam, aim, ease(4.5, dt));
    }
    fn draw(&self, d: &mut Draw) {
        for i in 0..COUNT {
            let s = &self.isles[i];
            if (s.y - self.cam).abs() > 17.0 || s.gone > 0.0 && s.gone < 2.3 {
                continue;
            }
            let drop = if s.gone > 0.0 { (2.6 - s.gone) * 6.0 } else { 0.0 };
            let at = At::new(v(self.at(i), s.y - s.push * 0.22 - drop, 0.0), i as f32);
            let top = match s.kind {
                Kind::Plain => rgb(0xE9738F),
                Kind::Slide => rgb(0x7FA6E6),
                Kind::Crumble => rgb(0xD9C3B0),
                Kind::Spring => GOLD,
            };
            d.drum(&at, v(0.0, -0.18, 0.0), s.r, s.r * 1.04, 0.18, 9, false, top);
            d.drum(&at, v(0.0, -0.82, 0.0), s.r * 0.22, s.r * 0.92, 0.48, 7, false, rgb(0x6E3A5E));
            if s.kind == Kind::Spring {
                d.heart(&At::new(v(self.at(i), s.y + 0.45, 0.0), self.t * 2.0), V3::default(), 0.32, 0.14, RED);
            }
        }
        let goal = &self.isles[COUNT - 1];
        d.heart(&At::new(v(0.0, goal.y + 3.2 + (self.t * 2.0).sin() * 0.2, 0.0), self.t * 1.4), V3::default(), 1.3, 0.5, GOLD);
        let mut bear = |p: V3, vy: f32, lean: f32, col: Col| {
            let k = (vy / 14.0).clamp(-0.5, 0.8);
            d.bear(&At::full(p + v(0.0, 0.05, 0.3), core::f32::consts::PI - lean * 0.7, 0.0, -lean * 0.18, 0.95), col, k);
        };
        bear(self.foe + v(0.0, 0.0, -0.9), self.foe_vy, 0.0, rgb(0x4E8FD8));
        bear(self.p, self.vel.y, self.face, RED);
        if self.stun <= 0.0 && self.extra {
            d.blob(self.p + v(0.0, 0.02, 0.3), 0.7, GOLD, 0.35);
        }
    }
    fn scene(&self, d: &mut Draw) {
        let mut rng = Rng::new(9);
        let top = self.isles[COUNT - 1].y;
        for i in 0..64 {
            let p = v(rng.range(-30.0, 30.0), rng.range(-14.0, top + 20.0), rng.range(-34.0, -14.0));
            let at = At::full(p, 0.0, 0.0, 0.0, rng.range(0.8, 2.2));
            if i % 3 == 0 {
                d.drum(&at, V3::default(), 1.8, 1.9, 0.2, 8, false, rgb(0xB9607F));
                d.drum(&at, v(0.0, -1.0, 0.0), 0.3, 1.7, 0.8, 7, false, rgb(0x6E3A5E));
                d.drum(&at, v(0.3, 0.9, 0.0), 0.7, 0.0, 0.9, 6, false, rgb(0x8E4A78));
            } else {
                for k in 0..3 {
                    d.ball(&at, v(k as f32 * 1.2 - 1.2, (k % 2) as f32 * 0.4, 0.0), v(1.1, 0.7, 0.7), rgb(0xF2C4CF));
                }
            }
        }
    }
    fn camera(&self, aspect: f32) -> (V3, V3, f32) {
        // Always wide enough to see both edges, whatever the phone's shape.
        let fov = 0.9f32;
        let far = ((WIDE + 0.9) / (aspect * (fov * 0.5).tan())).max(12.0);
        (v(self.p.x * 0.12, self.cam + 2.2, far), v(self.p.x * 0.08, self.cam, 0.0), fov)
    }
    fn look(&self) -> Look {
        // The sky darkens towards space as you climb.
        let k = (self.cam / self.isles[COUNT - 1].y).clamp(0.0, 1.0);
        Look { top: mix(rgb(0x6D3B86), rgb(0x0F0A2A), k), low: mix(rgb(0xF6A08E), rgb(0x5C2A6E), k), fog: 0.016 }
    }
    fn pack(&self, w: &mut Wr) {
        w.f(self.p.x, 16.0);
        w.f(self.p.y, 320.0);
        w.f(self.vel.y, 64.0);
        w.u8(self.best as u8);
        w.u16(self.time);
    }
    fn unpack(&mut self, r: &mut Rd) {
        self.foe_to = v(r.f(16.0), r.f(320.0), 0.0);
        self.foe_vy = r.f(64.0);
        self.foe_best = r.u8().min(COUNT as u8);
        self.foe_time = r.u16();
    }
    fn outcome(&self) -> Option<Outcome> {
        match (self.time, self.foe_time) {
            (0, 0) => None,
            (0, _) => Some(Outcome::Lose),
            (_, 0) => Some(Outcome::Win),
            (a, b) if a == b => Some(Outcome::Draw),
            (a, b) => Some(if a < b { Outcome::Win } else { Outcome::Lose }),
        }
    }
    fn hud(&self) -> Hud {
        let pc = |i: usize| (i * 100 / (COUNT - 1)) as f32;
        Hud { mine: pc(self.best), theirs: pc(self.foe_best as usize), a: self.extra as u8 as f32, b: 0.0, c: 0.0 }
    }
    fn fx(&mut self) -> u8 {
        core::mem::take(&mut self.fx)
    }
    fn think(&self, level: f32) -> Input {
        // Aim for the highest island this hop can still reach.
        let mut goal = self.best;
        for i in self.best..(self.best + 3).min(COUNT) {
            let rise = self.isles[i].y - self.p.y;
            let reach = if self.vel.y > 0.0 { self.vel.y * self.vel.y / (2.0 * -GRAV) } else { 0.0 };
            if self.isles[i].gone <= 0.0 && rise < reach - 0.15 {
                goal = i;
            }
        }
        let dx = self.at(goal) - self.p.x;
        let low = self.vel.y < -3.0 && self.p.y - self.isles[self.best].y < 1.0 && dx.abs() > 1.2;
        Input { x: (dx * 1.4).clamp(-1.0, 1.0) * (0.6 + level * 0.4), y: 0.0, buttons: if low && level > 0.3 { BTN_A } else { 0 } }
    }
}
