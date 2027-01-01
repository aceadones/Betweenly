//! Driving in the Hangout's city: how a car and a motorbike move, the other cars, and what they all look like.
//!
//! The phone of whoever drives works out the vehicle; the passenger's phone follows it. The other cars come from the
//! clock, so both phones see the same traffic without sending anything.
use super::draw::{rgb, Col};
use super::math::*;
use super::mesh::{Mesh, Tf};
use super::world::{Block, World, DECK, LANE, YARD};
use core::f32::consts::{PI, TAU};

pub const GAS: u8 = 1;
pub const BRAKE: u8 = 2;
pub const HAND: u8 = 4;
/// Streets lie this far apart, from -HALF to HALF.
pub const GRID: f32 = 56.0;
pub const HALF: f32 = 112.0;
/// From the middle of the highway to its edge, and to the rail.
pub const WIDE: f32 = 9.5;
const RAIL: f32 = 11.5;

/// Two cars and two motorbikes, where the even ones are cars, and last the helicopter.
pub const RIDES: usize = 5;
pub fn is_bike(i: usize) -> bool {
    i % 2 == 1
}
/// What each one is painted.
pub const PAINT: [Col; RIDES] = [rgb(0xE8476B), rgb(0x8C1F33), rgb(0x3F7FC4), rgb(0x2C5A4A), rgb(0xE0607E)];
/// From the front axle to the rear one.
const BASE: f32 = 2.55;
/// How far the front wheels may turn at this speed: never more than the tyres can hold.
fn most(vf: f32, bike: bool) -> f32 {
    (BASE * if bike { 9.0 } else { 10.0 } / (vf * vf).max(1.0)).atan().min(0.58)
}
#[derive(Clone, Copy, Default)]
pub struct Ride {
    pub p: V3,
    pub yaw: f32,
    pub v: V3,
    /// How fast it turns.
    pub r: f32,
    pub steer: f32,
    /// How far the steering wheel or the handlebar is turned, -1 to 1.
    pub wheel: f32,
    /// How loose the rear is after the hand brake, 0 to 1.
    pub loose: f32,
    /// How high the front wheel of a motorbike is, as an angle.
    pub lift: f32,
    pub gas: f32,
    pub brake: bool,
    pub hand: bool,
    /// How much the rear slides, 0 to 1.
    pub slip: f32,
    pub spin: f32,
    /// Leaning of the body: to the right, and back.
    pub lean: V3,
    /// Counts who touched it last.
    pub seq: u8,
}
impl Ride {
    pub fn speed(&self) -> f32 {
        self.v.flat()
    }
    pub fn forward(&self) -> f32 {
        self.v.dot(dir(self.yaw))
    }
    pub fn tf(&self, bike: bool) -> Tf {
        if !bike {
            return Tf::new(self.p, self.yaw, self.lean.z, self.lean.x);
        }
        // A motorbike leans on its tyres, and stands up on the rear one.
        let rear = v(0.0, 0.0, 0.86);
        let t = Tf::new(self.p, self.yaw, 0.0, -self.lean.x).then(&Tf::new(rear, 0.0, self.lift + self.lean.z, 0.0));
        t.then(&Tf::new(-rear, 0.0, 0.0, 0.0))
    }
    /// One moment of driving. The tyres hold the road; only the hand brake lets the rear of a car slide. On a
    /// motorbike that button, with gas, lifts the front wheel.
    pub fn step(&mut self, dt: f32, x: f32, buttons: u8, bike: bool, soft: bool) {
        let gas = (buttons & GAS != 0) as u8 as f32;
        self.gas = lerp(self.gas, gas, ease(7.0, dt));
        (self.brake, self.hand) = (buttons & BRAKE != 0, buttons & HAND != 0);
        let was = self.forward();
        let slide = self.hand && !bike;
        // Small moves of the thumb steer finely. Letting go straightens quicker than turning in.
        let x = x.clamp(-1.0, 1.0);
        let goal = x * (0.5 + 0.5 * x.abs());
        self.wheel += (goal - self.wheel) * ease(if goal.abs() < self.wheel.abs() { 11.0 } else { 6.5 }, dt);
        let n = 4;
        let h = dt / n as f32;
        for _ in 0..n {
            let f = dir(self.yaw);
            let (mut vf, mut vl) = (self.v.dot(f), self.v.dot(v(-f.z, 0.0, f.x)));
            let go = vf.abs();
            self.steer = self.wheel * most(vf, bike) * (1.0 - self.lift * 0.8);
            let to = if slide && vf > 6.0 && self.wheel.abs() > 0.15 { 1.0 } else { 0.0 };
            self.loose += (to - self.loose) * ease(if to > 0.0 { 9.0 } else { 2.6 }, h);
            // Turning: where the front wheels point, and further round while the rear is loose, up to a good angle.
            let beta = if vf > 3.0 { vl.atan2(vf) } else { 0.0 };
            let more = 1.0 + 1.5 * self.loose * (1.0 - beta.abs() / 0.62).clamp(-0.5, 1.0);
            let turn = (vf * self.steer.tan() / BASE * more * if soft { 0.85 } else { 1.0 }).clamp(-2.6, 2.6);
            self.r += (turn - self.r) * ease(12.0, h);
            // Engine, brakes, air.
            let (push, top) = if bike { (9.5, 43.0) } else { (8.2, 38.0) };
            let mut al = self.gas * push * (1.0 - (vf / top).powi(2)).clamp(0.0, 1.0);
            if self.brake || self.hand && bike && gas == 0.0 {
                al += if vf > 0.4 { -13.0 } else if self.brake { -4.5 * (1.0 + vf / 8.0).clamp(0.0, 1.0) } else { -vf * 8.0 };
            }
            if slide {
                al -= 5.5 * (vf / 1.5).clamp(-1.0, 1.0);
            }
            al -= vf * (0.02 + if soft { 0.42 } else { 0.0 }) + if gas == 0.0 && !self.brake { 1.6 * (vf / 0.8).clamp(-1.0, 1.0) } else { 0.0 };
            // Seen from the vehicle the road turns away under it, and the tyres pull it back in line.
            let (v0, hold) = (vf, lerp(if soft { 6.0 } else { 15.0 }, 1.2, self.loose));
            vf += (al + vl * self.r) * h;
            vl = (vl - v0 * self.r * h) * (-hold * h).exp();
            if go < 3.0 {
                vl *= (-20.0 * h).exp();
            }
            // `vf` and `vl` already count the turn, so they belong to the new heading.
            self.yaw += self.r * h;
            let f = dir(self.yaw);
            self.v = f * vf + v(-f.z, 0.0, f.x) * vl;
            self.p = self.p + self.v * h;
            let off = ((vl.abs() - 1.8) / 4.0).clamp(0.0, 1.0);
            self.slip = lerp(self.slip, if slide && go > 5.0 { off.max(0.35) } else { off * self.loose.sqrt() }, ease(12.0, h));
        }
        self.yaw = turn(0.0, self.yaw);
        self.dress(dt, (self.forward() - was) / dt, bike);
    }
    /// What only shows: turning wheels, the body leaning, and the front wheel in the air.
    pub fn dress(&mut self, dt: f32, push: f32, bike: bool) {
        let vf = self.forward();
        self.spin = (self.spin + vf / if bike { 0.40 } else { 0.36 } * dt).rem_euclid(TAU * 5.0);
        let side = (self.r * vf).clamp(-14.0, 14.0);
        let to = if bike {
            v((side / 9.8).atan().clamp(-0.72, 0.72), 0.0, push.clamp(-9.0, 9.0) * 0.004)
        } else {
            v(side * 0.006, 0.0, push.clamp(-12.0, 12.0) * 0.004)
        };
        self.lean = self.lean.lerp(to, ease(if bike { 8.0 } else { 6.0 }, dt));
        let up = bike && self.hand && self.gas > 0.3 && vf > 2.5;
        let sway = (self.spin * 0.4).sin() * 0.035;
        self.lift = if up { lerp(self.lift, 0.62 + sway, ease(3.2, dt)) } else { (self.lift - (0.5 + (0.62 - self.lift).max(0.0) * 4.0) * dt).max(0.0) };
    }
    /// The circles it is solid in: two centres and their size.
    pub fn round(&self, bike: bool) -> ([V3; 2], f32) {
        let (l, r) = if bike { (0.72, 0.50) } else { (1.15, 1.05) };
        ([self.p + dir(self.yaw) * l, self.p - dir(self.yaw) * l], r)
    }
    /// Pushed along `n`, which points away from what was hit. Returns how hard it was.
    fn knock(&mut self, n: V3, deep: f32, at: V3, v0: V3) -> f32 {
        self.p = self.p + n * deep;
        let into = (self.v - v0).dot(n);
        if into >= 0.0 {
            return 0.0;
        }
        self.v = self.v - n * (into * 1.28);
        let arm = at - self.p;
        self.r = (self.r - (arm.x * n.z - arm.z * n.x) * into * 0.10).clamp(-2.5, 2.5);
        -into
    }
    /// Walls, the rail and everything round in `others` (centre, size, speed). Returns the hardest knock.
    pub fn collide(&mut self, w: &World, others: &[(V3, f32, V3)], bike: bool) -> f32 {
        let mut hard = 0.0f32;
        for i in 0..2 {
            let (c, r) = self.round(bike);
            let c = c[i];
            for b in w.near(c) {
                let near = v(c.x.clamp(b.a.x, b.b.x), c.y, c.z.clamp(b.a.z, b.b.z));
                let d = v(c.x - near.x, 0.0, c.z - near.z);
                let l = d.flat();
                if l < r && b.b.y > DECK + 0.3 && b.a.y < DECK + 1.7 {
                    let n = if l > 1e-3 { d * (1.0 / l) } else { (c - (b.a + b.b) * 0.5).norm() };
                    hard = hard.max(self.knock(v(n.x, 0.0, n.z).norm(), r - l, near, V3::default()));
                }
            }
            for (q, size, v0) in others {
                let d = v(c.x - q.x, 0.0, c.z - q.z);
                let l = d.flat();
                if l < r + size && l > 1e-3 {
                    hard = hard.max(self.knock(d * (1.0 / l), r + size - l, *q, *v0));
                }
            }
            if let Some((n, deep)) = w.keep(c, r, false) {
                hard = hard.max(self.knock(n, deep, c, V3::default()));
            }
        }
        hard
    }
}
/// How far outside the middle of the highway the rail stands. At the lookout over the bay there is more room.
pub fn rail(p: V3) -> f32 {
    if p.z < 0.0 && p.x.abs() < 22.0 { 27.0 } else { RAIL }
}

/// One of the other cars.
pub struct Cab {
    /// None on the highway, otherwise the block it goes round.
    block: Option<(f32, f32)>,
    way: f32,
    lane: f32,
    base: f32,
    speed: f32,
    kind: u8,
    col: Col,
    /// How far it is behind its plan because somebody was in the way, and how fast it goes now.
    lag: f32,
    now: f32,
    pub p: V3,
    pub yaw: f32,
}
pub fn cabs(w: &World) -> Vec<Cab> {
    let mut r = Rng::new(77);
    let cols = [rgb(0xF2EDE4), rgb(0x5B87B8), rgb(0x8F95A3), rgb(0xB4564F), rgb(0x3F6F62), rgb(0x46465A), rgb(0xD9A441)];
    let mut out = Vec::new();
    let mut add = |block, way, lane, base, speed| {
        let k = r.next() % 8;
        let (kind, col) = match k {
            0 => (1, rgb(0xF6C445)),
            1 | 2 => (2, cols[(r.next() % 7) as usize]),
            3 | 4 => (3, cols[(r.next() % 7) as usize]),
            _ => (0, cols[(r.next() % 7) as usize]),
        };
        out.push(Cab { block, way, lane, base, speed, kind, col, lag: 0.0, now: speed, p: V3::default(), yaw: 0.0 });
    };
    let long = w.long();
    for way in [1.0, -1.0] {
        for (lane, speed) in [(2.5, 22.0), (6.6, 17.0)] {
            for i in 0..6 {
                add(None, way, lane, long * (i as f32 + 0.37 * (i % 3) as f32 + lane * 0.1) / 6.0, speed);
            }
        }
    }
    for i in -2..2 {
        for j in -2..2 {
            if (i, j) != (0, 0) {
                add(Some((i as f32 * GRID, j as f32 * GRID)), 1.0, 3.4, (i * 31 + j * 57 + 200) as f32, 8.5);
            }
        }
    }
    out
}
/// Once round a block, always turning right, with round corners. Returns the place and the heading.
fn round_block((x, z): (f32, f32), s: f32, lane: f32) -> (V3, f32) {
    let (side, c) = (GRID - 2.0 * lane, 5.0);
    let (line, arc) = (side - 2.0 * c, c * PI / 2.0);
    let s = s.rem_euclid(4.0 * (line + arc));
    let n = (s / (line + arc)) as usize % 4;
    let t = s - n as f32 * (line + arc);
    let yaw = n as f32 * PI / 2.0;
    let mid = v(x + GRID / 2.0, DECK, z + GRID / 2.0);
    let (f, r) = (dir(yaw), dir(yaw + PI / 2.0));
    let h = side / 2.0;
    if t < line {
        (mid - r * h + f * (t - line / 2.0), yaw)
    } else {
        let a = (t - line) / c;
        (mid - r * (h - c) + f * (line / 2.0) - dir(yaw + PI / 2.0 + a) * c, yaw + a)
    }
}
impl Cab {
    fn at(&self, w: &World, clock: f64) -> (V3, f32) {
        let s = self.base + ((clock * self.speed as f64) % (if self.block.is_some() { 1e5 } else { w.long() as f64 })) as f32 - self.lag;
        match self.block {
            Some(b) => round_block(b, s, self.lane),
            None => {
                let (p, t) = w.along(s * self.way);
                let t = t * self.way;
                (p + v(-t.z, 0.0, t.x) * self.lane, heading(t))
            }
        }
    }
    pub fn vel(&self) -> V3 {
        dir(self.yaw) * self.now
    }
    /// Moves on, and waits behind whatever is in the way.
    pub fn step(&mut self, w: &World, clock: f64, dt: f32, before: &[(V3, f32, V3)]) {
        let f = dir(self.yaw);
        let see = 5.5 + self.now * 0.9;
        let stop = before.iter().any(|(q, r, _)| {
            let d = *q - self.p;
            let (ahead, side) = (d.dot(f), d.x * -f.z + d.z * f.x);
            ahead > 0.5 && ahead < see + r && side.abs() < 1.15 + r * 0.8
        });
        let goal = if stop { 0.0 } else if self.lag > 1.0 { self.speed * 1.2 } else { self.speed };
        self.now += (goal - self.now).clamp(-16.0 * dt, 5.0 * dt);
        self.lag = (self.lag + (self.speed - self.now) * dt).max(0.0);
        (self.p, self.yaw) = self.at(w, clock);
    }
    pub fn halt(&mut self) {
        self.now = 0.0;
    }
    pub fn round(&self) -> [(V3, f32, V3); 2] {
        let f = dir(self.yaw);
        if self.kind == 3 {
            return [(self.p + f * 0.72, 0.55, self.vel()), (self.p - f * 0.72, 0.55, self.vel())];
        }
        [(self.p + f * 1.15, 1.05, self.vel()), (self.p - f * 1.15, 1.05, self.vel())]
    }
    pub fn draw(&self, m: &mut Mesh, clock: f64, near: bool) {
        let t = Tf::new(self.p, self.yaw, 0.0, 0.0);
        let (c, glass) = (self.col, rgb(0x20242F));
        if self.kind == 3 {
            return self.pod(m, near);
        }
        let tall = self.kind == 2;
        let roof = if tall { 1.95 } else { 1.45 };
        loft(m, &t, &[(-2.15, 0.82, 0.74, 0.34, 0.62), (-1.9, 0.96, 0.88, 0.26, 0.76), (-0.9, 1.0, 0.93, 0.25, 0.88), (1.5, 1.0, 0.93, 0.25, 0.92), (1.95, 0.96, 0.86, 0.28, 0.88), (2.15, 0.84, 0.76, 0.36, 0.70)], c);
        // The windows are one dark piece: nobody can look in.
        let (a, b) = if tall { (-1.25, 2.0) } else { (-0.85, 1.62) };
        loft(m, &t, &[(a, 0.90, 0.88, 0.84, 0.88), (a + 0.62, 0.90, 0.76, 0.84, roof - 0.06), (b - 0.5, 0.90, 0.76, 0.84, roof - 0.06), (b, 0.88, 0.86, 0.84, 0.92)], glass);
        m.cube(&t, v(-0.74, roof - 0.08, a + 0.62), v(0.74, roof, b - 0.5), c);
        if self.kind == 1 {
            m.glow = 0.7;
            m.cube(&t, v(-0.28, roof, 0.1), v(0.28, roof + 0.2, 0.36), rgb(0xFFE9A8));
            m.glow = 0.0;
        }
        if !near {
            m.cube(&t, v(-0.98, 0.02, -1.6), v(0.98, 0.3, 1.6), rgb(0x1D1C22));
            return lights(m, &t, self.now < self.speed * 0.6);
        }
        wheels(m, &t, 0.0, (clock * self.speed as f64 / 0.36 % TAU as f64) as f32 * (self.now > 0.3) as u8 as f32, 8);
        lights(m, &t, self.now < self.speed * 0.6);
    }
}
impl Cab {
    /// A motorbike with a closed dark hood over its seat. It leans into the corners.
    fn pod(&self, m: &mut Mesh, near: bool) {
        let bend = self.block.is_some() && (self.yaw / (PI / 2.0)).fract().abs() > 0.02 && (self.yaw / (PI / 2.0)).fract().abs() < 0.98;
        let t = Tf::new(self.p, self.yaw, 0.0, if bend { -0.28 * (self.now / 8.5).min(1.0) } else { 0.0 });
        let n = if near { 14 } else { 7 };
        for z in [-0.78f32, 0.78] {
            m.rod(&t, v(-0.10, 0.34, z), v(0.10, 0.34, z), 0.34, 0.34, n, rgb(0x1D1C22));
            m.rod(&t, v(-0.11, 0.34, z), v(0.11, 0.34, z), 0.19, 0.19, n, rgb(0xB9B4C0));
        }
        loft(m, &t, &[(-1.02, 0.12, 0.10, 0.52, 0.78), (-0.72, 0.24, 0.20, 0.34, 0.98), (-0.1, 0.27, 0.22, 0.26, 0.80), (0.5, 0.27, 0.22, 0.28, 0.84), (1.12, 0.14, 0.10, 0.60, 0.92)], self.col);
        loft(m, &t, &[(-0.66, 0.20, 0.15, 0.90, 1.02), (-0.28, 0.25, 0.17, 0.78, 1.52), (0.34, 0.25, 0.17, 0.80, 1.62), (0.86, 0.17, 0.12, 0.84, 1.10)], rgb(0x20242F));
        m.rod(&t, v(-0.36, 0.98, -0.52), v(0.36, 0.98, -0.52), 0.022, 0.022, 4, rgb(0xB9B4C0));
        m.glow = 1.0;
        m.egg(&t, v(0.0, 0.74, -1.0), v(0.11, 0.10, 0.07), 6, 0.0, rgb(0xFFF3D6));
        m.glow = if self.now < self.speed * 0.6 { 1.0 } else { 0.35 };
        m.cube(&t, v(-0.09, 0.74, 1.10), v(0.09, 0.84, 1.15), rgb(0xFF2F3E));
        m.glow = 0.0;
    }
}
fn lights(m: &mut Mesh, t: &Tf, brake: bool) {
    for x in [-0.64f32, 0.64] {
        m.glow = 1.0;
        m.egg(t, v(x, 0.60, -2.08), v(0.15, 0.10, 0.09), 6, 0.0, rgb(0xFFF3D6));
        m.glow = if brake { 1.0 } else { 0.35 };
        m.cube(t, v(x - 0.17, 0.60, 2.06), v(x + 0.17, 0.72, 2.17), rgb(0xFF2F3E));
    }
    m.glow = 0.0;
}
fn wheels(m: &mut Mesh, t: &Tf, steer: f32, spin: f32, n: usize) {
    for (x, z) in [(-0.9f32, -1.32f32), (0.9, -1.32), (-0.9, 1.32), (0.9, 1.32)] {
        let w = t.then(&Tf::new(v(x, 0.36, z), if z < 0.0 { steer } else { 0.0 }, -spin, 0.0));
        let o = x.signum() * 0.12;
        m.rod(&w, v(-0.13, 0.0, 0.0), v(0.13, 0.0, 0.0), 0.36, 0.36, n, rgb(0x1D1C22));
        for a in 0..3 {
            let (s, c) = (a as f32 * PI / 3.0).sin_cos();
            m.rod(&w, v(o * 1.15, s * 0.22, c * 0.22), v(o * 1.15, -s * 0.22, -c * 0.22), 0.035, 0.035, 3, rgb(0xD8D3DA));
        }
    }
}
/// A smooth-sided body from slices across it: where, half as wide below, half as wide above, its foot and its top.
fn loft(m: &mut Mesh, t: &Tf, s: &[(f32, f32, f32, f32, f32)], col: Col) {
    let ring = |q: &(f32, f32, f32, f32, f32)| [v(-q.1, q.3, q.0), v(-q.1 * 1.02, lerp(q.3, q.4, 0.55), q.0), v(-q.2, q.4, q.0), v(q.2, q.4, q.0), v(q.1 * 1.02, lerp(q.3, q.4, 0.55), q.0), v(q.1, q.3, q.0)].map(|p| t.at(p));
    for w in s.windows(2) {
        let (a, b) = (ring(&w[0]), ring(&w[1]));
        for i in 0..5 {
            let n = (a[i + 1] - a[i]).cross(b[i] - a[i]).norm();
            m.quad(a[i], a[i + 1], b[i + 1], b[i], n, col);
        }
    }
    for (q, k) in [(&s[0], -1.0), (&s[s.len() - 1], 1.0)] {
        let a = ring(q);
        for i in 1..5 {
            m.tri(a[0], a[i], a[i + 1 - (i == 5) as usize], t.dir(v(0.0, 0.0, k)), col);
        }
    }
}
/// Our car: open at the top, so both of us can be seen, with a steering wheel that turns.
pub fn car(m: &mut Mesh, r: &Ride, on: bool, c: Col) {
    let t = r.tf(false);
    let (cream, dark) = (rgb(0xF3DDCB), rgb(0x2B222B));
    loft(m, &t, &[(-2.2, 0.80, 0.72, 0.34, 0.60), (-1.95, 0.98, 0.88, 0.26, 0.74), (-0.72, 1.04, 0.97, 0.25, 0.90)], c);
    loft(m, &t, &[(1.10, 1.04, 0.97, 0.25, 0.94), (1.85, 1.00, 0.90, 0.28, 0.90), (2.2, 0.86, 0.78, 0.38, 0.72)], c);
    for k in [-1.0f32, 1.0] {
        let (a, b) = if k < 0.0 { (-1.04, -0.93) } else { (0.93, 1.04) };
        m.cube(&t, v(a, 0.25, -0.74), v(b, 0.91, 1.12), c);
        m.cube(&t, v(a - 0.01, 0.90, -0.74), v(b + 0.01, 0.95, 1.12), cream);
        m.rod(&t, v(0.93 * k, 0.90, -0.70), v(0.80 * k, 1.56, -0.34), 0.035, 0.03, 5, cream);
        // A mirror each.
        m.egg(&t, v(1.12 * k, 1.00, -0.52), v(0.10, 0.07, 0.05), 6, 0.0, c);
        // Seats.
        m.cube(&t, v(0.48 * k - 0.38, 0.30, -0.05), v(0.48 * k + 0.38, 0.42, 0.80), cream);
        m.cube(&t, v(0.48 * k - 0.38, 0.40, 0.76), v(0.48 * k + 0.38, 1.12, 0.94), cream);
    }
    m.rod(&t, v(-0.80, 1.56, -0.34), v(0.80, 1.56, -0.34), 0.03, 0.03, 5, cream);
    m.cube(&t, v(-0.93, 0.24, -0.74), v(0.93, 0.30, 1.12), dark);
    m.cube(&t, v(-0.93, 0.66, -0.74), v(0.93, 0.93, -0.50), dark);
    // The dashboard: a speedometer with a needle, and a little heart light.
    m.glow = 0.55;
    m.cube(&t, v(-0.64, 0.72, -0.499), v(-0.32, 0.90, -0.49), rgb(0x6A2B47));
    m.cube(&t, v(0.06, 0.76, -0.499), v(0.30, 0.87, -0.49), rgb(0x3D5E8C));
    m.glow = 1.0;
    let a = lerp(2.3, -2.3, (r.speed() / 40.0).clamp(0.0, 1.0));
    m.rod(&t, v(-0.48, 0.79, -0.482), v(-0.48 - a.sin() * 0.08, 0.79 + a.cos() * 0.08, -0.482), 0.008, 0.004, 4, rgb(0xFFD08A));
    m.glow = 0.0;
    let w = t.then(&Tf::new(v(-0.48, 0.93, -0.36), 0.0, -0.42, 0.0)).then(&Tf::new(V3::default(), 0.0, 0.0, -r.wheel * 2.3));
    ring(m, &w, 0.19, 0.020, 28, dark);
    for a in [PI * 1.5, PI * 0.06, PI * 0.94] {
        m.rod(&w, V3::default(), v(a.cos() * 0.18, a.sin() * 0.18, 0.0), 0.016, 0.012, 8, cream);
    }
    m.egg(&w, V3::default(), v(0.045, 0.045, 0.02), 14, 0.0, c);
    m.cube(&t, v(-0.28, 0.44, 2.17), v(0.28, 0.58, 2.21), cream);
    wheels(m, &t, r.wheel * lerp(0.52, 0.16, (r.speed() / 26.0).min(1.0)), r.spin, 12);
    if on {
        lights(m, &t, r.brake || r.hand);
    }
}
fn ring(m: &mut Mesh, t: &Tf, r: f32, thick: f32, n: usize, col: Col) {
    let p = |i: usize| {
        let (s, c) = (i as f32 / n as f32 * TAU).sin_cos();
        v(c * r, s * r, 0.0)
    };
    for i in 0..n {
        m.rod(t, p(i), p(i + 1), thick, thick, 5, col);
    }
}
/// A big heavy cruiser: fat tyres, a round tank, a V of two cylinders, long pipes and a wide handlebar.
pub fn bike(m: &mut Mesh, r: &Ride, on: bool, c: Col) {
    let t = r.tf(true);
    let (cream, dark, chrome, steel) = (rgb(0xF3DDCB), rgb(0x26242C), rgb(0xD6D1DA), rgb(0x8F8B96));
    let turn = r.wheel * lerp(0.50, 0.10, (r.speed() / 20.0).min(1.0));
    // Everything that turns with the handlebar hangs on a raked fork.
    let h = t.then(&Tf::new(v(0.0, 0.0, -0.98), turn, 0.0, 0.0));
    let wheel = |m: &mut Mesh, w: &Tf, wide: f32| {
        m.rod(w, v(-wide, 0.0, 0.0), v(wide, 0.0, 0.0), 0.40, 0.40, 16, dark);
        for k in [-1.0f32, 1.0] {
            m.rod(w, v(wide * k, 0.0, 0.0), v((wide + 0.012) * k, 0.0, 0.0), 0.27, 0.25, 14, steel);
            m.rod(w, v(wide * k, 0.0, 0.0), v((wide + 0.05) * k, 0.0, 0.0), 0.08, 0.06, 8, chrome);
            for a in 0..4 {
                let (s, q) = (a as f32 * PI / 4.0).sin_cos();
                let x = (wide + 0.022) * k;
                m.rod(w, v(x, s * 0.24, q * 0.24), v(x, -s * 0.24, -q * 0.24), 0.018, 0.018, 3, cream);
            }
        }
    };
    wheel(m, &h.then(&Tf::new(v(0.0, 0.40, 0.0), 0.0, -r.spin, 0.0)), 0.115);
    wheel(m, &t.then(&Tf::new(v(0.0, 0.40, 0.86), 0.0, -r.spin, 0.0)), 0.16);
    // Mudguards, as arcs of plates over the tyres.
    let guard = |m: &mut Mesh, t: &Tf, z: f32, wide: f32, from: f32, to: f32| {
        let p = |i: usize, x: f32| {
            let a = lerp(from, to, i as f32 / 7.0);
            (v(x, 0.40 + a.cos() * 0.475, z + a.sin() * 0.475), v(0.0, a.cos(), a.sin()))
        };
        for i in 0..7 {
            let (a, n) = p(i, -wide);
            let (b, _) = p(i + 1, -wide);
            let (a2, b2) = (v(wide, a.y, a.z), v(wide, b.y, b.z));
            m.quad(t.at(a), t.at(a2), t.at(b2), t.at(b), t.dir(n), c);
            for k in [-1.0f32, 1.0] {
                let (q, w) = (v(wide * k, a.y, a.z), v(wide * k, b.y, b.z));
                m.quad(t.at(q), t.at(w), t.at(w - p(i + 1, 0.0).1 * 0.11), t.at(q - n * 0.11), t.dir(v(k, 0.0, 0.0)), c);
            }
        }
    };
    guard(m, &h, 0.0, 0.15, -0.7, 1.25);
    guard(m, &t, 0.86, 0.20, -1.0, 1.35);
    // Frame, tank and saddle.
    for k in [-0.13f32, 0.13] {
        m.rod(&t, v(k, 0.34, -0.42), v(k, 0.34, 0.50), 0.04, 0.04, 6, dark);
        m.rod(&t, v(k, 0.34, -0.42), v(k * 0.4, 0.92, -0.62), 0.04, 0.04, 6, dark);
        m.rod(&t, v(k * 1.5, 0.40, 0.86), v(k * 1.5, 0.74, 0.36), 0.035, 0.035, 6, chrome);
    }
    m.egg(&t, v(0.0, 0.86, -0.24), v(0.25, 0.17, 0.42), 14, 0.0, c);
    m.egg(&t, v(0.0, 1.02, -0.26), v(0.07, 0.02, 0.07), 8, 0.0, chrome);
    for k in [-1.0f32, 1.0] {
        m.egg(&t, v(0.235 * k, 0.88, -0.24), v(0.025, 0.07, 0.15), 8, 0.0, cream);
    }
    m.egg(&t, v(0.0, 0.73, 0.28), v(0.24, 0.085, 0.34), 12, 0.0, dark);
    m.egg(&t, v(0.0, 0.84, 0.82), v(0.19, 0.075, 0.28), 12, 0.0, dark);
    m.rod(&t, v(-0.14, 0.90, 1.10), v(-0.11, 1.22, 1.20), 0.02, 0.02, 5, chrome);
    m.rod(&t, v(0.14, 0.90, 1.10), v(0.11, 1.22, 1.20), 0.02, 0.02, 5, chrome);
    m.egg(&t, v(0.0, 1.18, 1.17), v(0.15, 0.10, 0.045), 8, 0.0, dark);
    // The engine: two finned cylinders in a V, a round cover, and two pipes along the right.
    m.cube(&t, v(-0.17, 0.27, -0.30), v(0.17, 0.48, 0.30), steel);
    for (z, a) in [(-0.10f32, -0.38f32), (0.10, 0.38)] {
        let top = v(0.0, 0.46 + a.cos() * 0.30, z + a.sin() * 0.30);
        for i in 0..4 {
            let q = v(0.0, 0.46, z).lerp(top, 0.25 + i as f32 * 0.22);
            m.rod(&t, q, q + (top - q).norm() * 0.035, 0.13, 0.13, 8, if i % 2 == 0 { chrome } else { steel });
        }
        m.rod(&t, v(0.12, top.y - 0.06, top.z), v(0.25, 0.34, z + 0.16), 0.035, 0.035, 6, chrome);
    }
    m.rod(&t, v(0.17, 0.42, 0.0), v(0.225, 0.42, 0.0), 0.14, 0.12, 12, chrome);
    for y in [0.28f32, 0.40] {
        m.rod(&t, v(0.25, y, 0.10), v(0.27, y + 0.02, 1.15), 0.045, 0.065, 8, chrome);
    }
    for k in [-1.0f32, 1.0] {
        m.cube(&t, v(0.30 * k - 0.10, 0.30, -0.30), v(0.30 * k + 0.10, 0.34, -0.06), dark);
        // A bag on each side.
        m.egg(&t, v(0.30 * k, 0.62, 0.90), v(0.10, 0.16, 0.26), 10, 0.0, rgb(0x6E4632));
        // Fork and handlebar.
        m.rod(&h, v(0.17 * k, 0.40, 0.0), v(0.13 * k, 1.04, 0.34), 0.035, 0.035, 7, chrome);
        m.rod(&h, v(0.10 * k, 1.04, 0.34), v(0.20 * k, 1.26, 0.38), 0.022, 0.022, 6, chrome);
        m.rod(&h, v(0.20 * k, 1.26, 0.38), v(0.44 * k, 1.22, 0.56), 0.022, 0.022, 6, chrome);
        m.rod(&h, v(0.38 * k, 1.23, 0.51), v(0.50 * k, 1.21, 0.60), 0.034, 0.034, 7, dark);
        m.rod(&h, v(0.34 * k, 1.24, 0.47), v(0.40 * k, 1.42, 0.42), 0.012, 0.012, 4, chrome);
        m.egg(&h, v(0.42 * k, 1.44, 0.42), v(0.085, 0.055, 0.02), 8, 0.0, chrome);
    }
    m.rod(&h, v(-0.17, 1.02, 0.33), v(0.17, 1.02, 0.33), 0.03, 0.03, 6, chrome);
    m.egg(&h, v(0.0, 1.00, 0.20), v(0.15, 0.15, 0.15), 12, 0.0, chrome);
    m.glow = if on { 1.0 } else { 0.1 };
    m.egg(&h, v(0.0, 1.00, 0.09), v(0.125, 0.125, 0.06), 12, 0.0, rgb(0xFFF3D6));
    m.glow = if !on { 0.1 } else if r.brake { 1.0 } else { 0.35 };
    m.egg(&t, v(0.0, 0.72, 1.33), v(0.08, 0.06, 0.04), 8, 0.0, rgb(0xFF2F3E));
    m.glow = 0.0;
}
/// Where a pet sits. Seat 0 drives.
pub fn seat(r: &Ride, bike: bool, role: u8) -> Tf {
    let q = match (bike, role) {
        (false, 0) => v(-0.48, 0.44, 0.34),
        (false, _) => v(0.48, 0.44, 0.34),
        (true, 0) => v(0.0, 0.84, 0.24),
        (true, _) => v(0.0, 0.93, 0.80),
    };
    r.tf(bike).then(&Tf::new(q, 0.0, 0.0, 0.0))
}
/// A soft cone of light on the road in front.
pub fn beam(m: &mut Mesh, p: V3, yaw: f32, a: f32) {
    let (f, r) = (dir(yaw), dir(yaw + PI / 2.0));
    let y = v(0.0, 0.05, 0.0);
    let q = p + f * 2.2 + y;
    let c = rgb(0xFFE2B0);
    m.flat([q - r * 0.7, q + r * 0.7, q + f * 11.0 + r * 3.4], c, [a, a, 0.0]);
    m.flat([q - r * 0.7, q + f * 11.0 + r * 3.4, q + f * 11.0 - r * 3.4], c, [a, 0.0, 0.0]);
}
/// Tints what was drawn since `from` with the street lamps above it.
pub fn lamplight(m: &mut Mesh, from: usize, l: f32) {
    let w = -(l.clamp(0.0, 1.0) * 0.44 * 127.0) as i8;
    for x in &mut m.v[from..] {
        if x.n[3] == 0 {
            x.n[3] = w;
        }
    }
}
impl World {
    /// How long the highway is, once round.
    pub fn long(&self) -> f32 {
        self.path.len() as f32 * self.gap
    }
    /// The middle of the highway after `s` metres, and which way it goes there.
    pub fn along(&self, s: f32) -> (V3, V3) {
        let n = self.path.len();
        if n == 0 {
            return (V3::default(), v(1.0, 0.0, 0.0));
        }
        let k = (s / self.gap).rem_euclid(n as f32);
        let (i, t) = (k as usize % n, k.fract());
        let at = |j: usize| self.path[(i + j) % n];
        (at(0).lerp(at(1), t), ((at(1) - at(0)) * (1.0 - t) + (at(2) - at(1)) * t).norm())
    }
    /// The nearest place on the highway: metres along it, how far outside its middle we are, and the way out.
    pub fn beside(&self, p: V3) -> (f32, f32, V3) {
        let n = self.path.len();
        if n == 0 {
            return (0.0, -99.0, v(1.0, 0.0, 0.0));
        }
        let mut best = (f32::MAX, 0);
        for (i, q) in self.path.iter().enumerate() {
            let d = (p.x - q.x).powi(2) + (p.z - q.z).powi(2);
            if d < best.0 {
                best = (d, i);
            }
        }
        let t = (self.path[(best.1 + 1) % n] - self.path[(best.1 + n - 1) % n]).norm();
        let out = v(t.z, 0.0, -t.x);
        let d = p - self.path[best.1];
        (best.1 as f32 * self.gap + d.dot(t), d.x * out.x + d.z * out.z, out)
    }
    /// On asphalt or a pavement, not on grass.
    pub fn paved(&self, p: V3) -> bool {
        let h = HALF + 10.5;
        if p.x < LANE[0].x && (p.z - LANE[0].z).abs() < YARD {
            return true;
        }
        p.x.abs() < h && p.z.abs() < h || p.x.abs() < 7.2 || p.z.abs() < 7.2 || self.beside(p).1.abs() < WIDE + 0.5 || p.z < 0.0 && p.x.abs() < 22.0 && self.beside(p).1 > 0.0
    }
    /// How much light the street lamps throw on this spot, 0 to 1.
    pub fn lamplit(&self, p: V3) -> f32 {
        if p.y > 12.0 {
            return 0.0;
        }
        let mut s = 0.0;
        for q in &self.posts {
            let d = (p.x - q.x).powi(2) + (p.z - q.z).powi(2);
            if d < 260.0 {
                s += (1.0 - d / 260.0).powi(2);
            }
        }
        s.min(1.0)
    }
    pub(super) fn solid_block(&mut self, a: V3, b: V3) {
        self.blocks.push(Block { a, b, glass: false });
    }
}
#[cfg(test)]
mod tests {
    use super::*;
    fn go(r: &mut Ride, secs: f32, x: f32, b: u8) {
        for _ in 0..(secs * 60.0) as usize {
            r.step(1.0 / 60.0, x, b, false, false);
            assert!(r.p.x.is_finite() && r.r.abs() < 4.0);
        }
    }
    fn angle(r: &Ride) -> f32 {
        if r.speed() < 1.0 { 0.0 } else { turn(heading(r.v), r.yaw).abs() }
    }
    #[test]
    fn it_drives_brakes_and_turns() {
        let mut r = Ride::default();
        go(&mut r, 3.0, 0.0, GAS);
        assert!(r.forward() > 15.0 && r.forward() < 28.0 && r.p.x.abs() < 0.01, "{}", r.forward());
        go(&mut r, 14.0, 0.0, GAS);
        assert!(r.forward() > 30.0 && r.forward() < 38.5, "{}", r.forward());
        go(&mut r, 4.0, 0.0, BRAKE);
        assert!(r.forward() < 0.5 && r.forward() > -9.0);
        // Right is right, and it goes round a street corner.
        let mut r = Ride { v: v(0.0, 0.0, -8.0), ..Ride::default() };
        go(&mut r, 1.6, 1.0, 0);
        assert!(r.yaw > 1.2, "yaw {}", r.yaw);
    }
    /// Gas, brake and steering alone never make it slide, at any speed.
    #[test]
    fn it_holds_the_road() {
        for bike in [false, true] {
            for speed in [5.0f32, 10.0, 16.0, 24.0, 34.0] {
                for b in [0, GAS, BRAKE] {
                    let mut r = Ride { v: v(0.0, 0.0, -speed), ..Ride::default() };
                    let mut most = 0.0f32;
                    for k in 0..180 {
                        r.step(1.0 / 60.0, if k < 90 { 1.0 } else { -1.0 }, b, bike, false);
                        // The brake ends in reverse, where the nose rightly points the other way.
                        if r.forward() > 3.0 {
                            most = most.max(angle(&r));
                        }
                        assert!(r.slip < 0.3, "bike {bike} at {speed}: slip {}", r.slip);
                    }
                    assert!(most < 0.17, "bike {bike} at {speed} with {b}: {most}");
                }
            }
        }
    }
    #[test]
    fn the_hand_brake_slides_and_catches() {
        let mut r = Ride { v: v(0.0, 0.0, -19.0), ..Ride::default() };
        go(&mut r, 0.25, 1.0, GAS);
        go(&mut r, 0.7, 1.0, HAND);
        let a = angle(&r);
        println!("hand brake: {a:.2} at {:.1}", r.speed());
        assert!(a > 0.2 && a < 0.9 && r.slip > 0.3, "angle {a} slip {}", r.slip);
        go(&mut r, 1.2, 0.0, GAS);
        assert!(angle(&r) < 0.1, "still sliding at {}", angle(&r));
    }
    #[test]
    fn a_bike_leans_and_lifts_its_wheel() {
        let mut r = Ride { v: v(0.0, 0.0, -12.0), ..Ride::default() };
        for _ in 0..60 {
            r.step(1.0 / 60.0, 1.0, 0, true, false);
        }
        assert!(r.lean.x > 0.4, "{}", r.lean.x);
        // It leans into the bend: the top is further right than the wheels.
        let side = dir(r.yaw + PI / 2.0);
        assert!((r.tf(true).at(v(0.0, 1.0, 0.0)) - r.p).dot(side) > 0.3);
        let mut r = Ride { v: v(0.0, 0.0, -8.0), ..Ride::default() };
        for _ in 0..90 {
            r.step(1.0 / 60.0, 0.0, GAS | HAND, true, false);
        }
        let t = r.tf(true);
        assert!(r.lift > 0.5 && t.at(v(0.0, 0.0, -0.98)).y > 0.7 && t.at(v(0.0, 0.0, 0.86)).y.abs() < 0.05);
        for _ in 0..60 {
            r.step(1.0 / 60.0, 0.0, GAS, true, false);
        }
        assert!(r.lift == 0.0);
    }
    #[test]
    fn nothing_leaves_the_city() {
        let w = World::build();
        assert!(w.solid.v.len() / 3 < 300_000, "{} triangles", w.solid.v.len() / 3);
        for i in 0..24 {
            let mut r = Ride { p: w.start[2], yaw: i as f32 * TAU / 24.0, ..Ride::default() };
            for k in 0..60 * 40 {
                let x = ((k as f32 * 0.013 + i as f32).sin() * 1.4).clamp(-1.0, 1.0) * (k > 200) as u8 as f32;
                r.step(1.0 / 60.0, x, GAS, i % 2 == 0, !w.paved(r.p));
                r.collide(&w, &[], i % 2 == 0);
                let out = w.beside(r.p).1;
                assert!(r.p.x.is_finite() && out < rail(r.p) + 0.5, "{} {} out {out}", r.p.x, r.p.z);
            }
        }
    }
    #[test]
    fn traffic_keeps_to_its_lane_and_stops_for_us() {
        let w = World::build();
        let mut all = cabs(&w);
        let (mut t, me) = (1.9e9f64, [(w.along(300.0).0 + v(0.0, 0.0, 0.0), 1.0, V3::default())]);
        for c in &mut all {
            c.step(&w, t, 0.0, &[]);
        }
        for _ in 0..60 * 30 {
            t += 1.0 / 60.0;
            for c in &mut all {
                let was = c.p;
                c.step(&w, t, 1.0 / 60.0, &me);
                assert!((c.p - was).len() < 0.6, "{} jumped {}", c.speed, (c.p - was).len());
                assert!(w.paved(c.p));
            }
        }
    }
}
