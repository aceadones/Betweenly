//! Driving in the Hangout's city: how a car and a motorbike move, the other cars, and what they all look like.
//!
//! The phone of whoever drives works out the vehicle; the passenger's phone follows it. The other cars come from the
//! clock, so both phones see the same traffic without sending anything.
use super::draw::{rgb, Col};
use super::math::*;
use super::mesh::{Mesh, Tf};
use super::world::{Block, World, DECK};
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

/// 0 is the car, 1 the motorbike.
#[derive(Clone, Copy, Default)]
pub struct Ride {
    pub p: V3,
    pub yaw: f32,
    pub v: V3,
    /// How fast it turns.
    pub r: f32,
    pub steer: f32,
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
        let k = if bike { -1.0 } else { 1.0 };
        Tf::new(self.p, self.yaw, self.lean.z, self.lean.x * k)
    }
    /// One moment of driving. Rear wheels push, the handbrake lets the rear go, and the nose finds its way back.
    pub fn step(&mut self, dt: f32, x: f32, buttons: u8, bike: bool, soft: bool) {
        let n = 4;
        let h = dt / n as f32;
        let gas = (buttons & GAS != 0) as u8 as f32;
        self.gas = lerp(self.gas, gas, ease(7.0, dt));
        (self.brake, self.hand) = (buttons & BRAKE != 0, buttons & HAND != 0);
        let was = self.forward();
        for _ in 0..n {
            let f = dir(self.yaw);
            let s = v(-f.z, 0.0, f.x);
            let (mut vf, mut vl) = (self.v.dot(f), self.v.dot(s));
            let speed = self.v.flat();
            let beta = if vf > 3.0 { vl.atan2(vf) } else { 0.0 };
            let most = 0.60 / (1.0 + vf.abs() * 0.05);
            // Thumbs are slower than hands: the front wheels look where the car is going by themselves.
            let goal = (x * most + beta * 0.72).clamp(-0.68, 0.68);
            self.steer += (goal - self.steer) * ease(11.0, h);
            let (a, b) = (1.25, 1.30);
            let base = vf.abs().max(2.5);
            let af = (vl + self.r * a).atan2(base) - self.steer * vf.signum();
            let ar = (vl - self.r * b).atan2(base);
            let tyre = |q: f32| -(1.45 * (7.5 * q).atan()).sin();
            let grip = if soft { 0.62 } else { 1.0 } * if bike { 1.08 } else { 1.0 };
            let push = self.gas * lerp(0.80, 0.50, (vf / 30.0).clamp(0.0, 1.0));
            let rear = (1.0 - push * push).sqrt() * if self.hand { 0.48 } else { 1.0 };
            let ff = tyre(af) * 6.6 * grip;
            let fr = tyre(ar) * 7.4 * grip * rear;
            let top = if bike { 43.0 } else { 38.0 };
            let mut al = self.gas * if bike { 10.0 } else { 8.6 } * (1.0 - vf / top).clamp(0.0, 1.0);
            if self.brake {
                al += if vf > 0.4 { -12.5 } else { -4.5 * (1.0 + vf / 8.0).clamp(0.0, 1.0) };
            }
            if self.hand {
                al -= 5.0 * (vf / 1.5).clamp(-1.0, 1.0);
            }
            al -= vf * (0.06 + if soft { 0.42 } else { 0.0 }) + if gas == 0.0 && !self.brake { 0.9 * (vf / 0.8).clamp(-1.0, 1.0) } else { 0.0 };
            al -= ff * self.steer.sin();
            let r0 = self.r;
            vf += (al + vl * r0) * h;
            vl += (ff * self.steer.cos() + fr - vf * r0) * h;
            self.r += (a * ff * self.steer.cos() - b * fr) / 1.9 * h;
            // Past a good angle the nose is held, so a slide is a drift and not a spin.
            let wild = (beta.abs() - 0.55).max(0.0) * (self.r * beta < 0.0) as u8 as f32;
            self.r *= (-(0.9 + wild * 16.0) * h).exp();
            // At walking pace the wheels simply roll.
            let k = ((speed - 2.0) / 3.0).clamp(0.0, 1.0);
            let roll = vf * self.steer.tan() / (a + b);
            self.r = lerp(roll, self.r, k).clamp(-3.2, 3.2);
            vl = lerp(roll * b, vl, k);
            self.v = f * vf + s * vl;
            self.yaw += self.r * h;
            self.p = self.p + self.v * h;
            let slide = if speed > 4.0 { ((vl.abs() - 1.6) / 4.0).clamp(0.0, 1.0) } else { 0.0 };
            self.slip = lerp(self.slip, if self.hand && speed > 5.0 { slide.max(0.35) } else { slide }, ease(12.0, h));
        }
        self.yaw = turn(0.0, self.yaw);
        self.dress(dt, (self.forward() - was) / dt, bike);
    }
    /// What only shows: turning wheels and the body leaning.
    pub fn dress(&mut self, dt: f32, push: f32, bike: bool) {
        self.spin = (self.spin + self.forward() / 0.36 * dt).rem_euclid(TAU * 5.0);
        let side = (self.r * self.forward()).clamp(-14.0, 14.0);
        let to = if bike { v(side * 0.045, 0.0, push.clamp(-9.0, 9.0) * 0.006) } else { v(side * 0.007, 0.0, push.clamp(-12.0, 12.0) * 0.005) };
        self.lean = self.lean.lerp(to, ease(7.0, dt));
    }
    /// The circles it is solid in: two centres and their size.
    pub fn round(&self, bike: bool) -> ([V3; 2], f32) {
        let (l, r) = if bike { (0.62, 0.48) } else { (1.15, 1.05) };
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
            for b in &w.blocks {
                let near = v(c.x.clamp(b.a.x, b.b.x), c.y, c.z.clamp(b.a.z, b.b.z));
                let d = v(c.x - near.x, 0.0, c.z - near.z);
                let l = d.flat();
                if l < r && b.b.y > DECK + 0.3 {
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
            let (_, out, n) = w.beside(c);
            let most = rail(c) - r;
            if out > most {
                hard = hard.max(self.knock(-n, out - most, c, V3::default()));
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
        [(self.p + f * 1.15, 1.05, self.vel()), (self.p - f * 1.15, 1.05, self.vel())]
    }
    pub fn draw(&self, m: &mut Mesh, clock: f64, near: bool) {
        let t = Tf::new(self.p, self.yaw, 0.0, 0.0);
        let (c, glass) = (self.col, rgb(0x20242F));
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
pub fn car(m: &mut Mesh, r: &Ride, on: bool) {
    let t = r.tf(false);
    let (c, cream, dark) = (rgb(0xE8476B), rgb(0xF3DDCB), rgb(0x2B222B));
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
    let w = t.then(&Tf::new(v(-0.48, 0.99, -0.36), 0.0, -0.45, 0.0)).then(&Tf::new(V3::default(), 0.0, 0.0, -r.steer * 4.2));
    ring(m, &w, 0.20, 0.024, 12, dark);
    for a in [PI * 1.5, PI * 0.06, PI * 0.94] {
        m.rod(&w, V3::default(), v(a.cos() * 0.19, a.sin() * 0.19, 0.0), 0.018, 0.014, 4, cream);
    }
    m.egg(&w, V3::default(), v(0.05, 0.05, 0.02), 6, 0.0, c);
    m.cube(&t, v(-0.28, 0.44, 2.17), v(0.28, 0.58, 2.21), cream);
    wheels(m, &t, r.steer, r.spin, 12);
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
pub fn bike(m: &mut Mesh, r: &Ride, on: bool) {
    let t = r.tf(true);
    let (c, cream, dark) = (rgb(0x59A6D9), rgb(0xF3DDCB), rgb(0x26242C));
    for (z, s) in [(-0.82f32, r.steer), (0.80, 0.0)] {
        let w = t.then(&Tf::new(v(0.0, 0.36, z), s + PI / 2.0, 0.0, 0.0));
        ring(m, &w, 0.29, 0.075, 12, dark);
        for a in 0..3 {
            let (s, k) = (a as f32 * PI / 3.0 - r.spin).sin_cos();
            m.rod(&w, v(k * 0.26, s * 0.26, 0.0), v(-k * 0.26, -s * 0.26, 0.0), 0.02, 0.02, 3, cream);
        }
    }
    loft(m, &t, &[(-0.52, 0.13, 0.10, 0.55, 0.80), (-0.25, 0.20, 0.17, 0.40, 0.88), (0.10, 0.18, 0.15, 0.34, 0.74), (0.95, 0.15, 0.13, 0.48, 0.70), (1.12, 0.08, 0.07, 0.62, 0.74)], c);
    m.cube(&t, v(-0.17, 0.70, 0.02), v(0.17, 0.78, 1.02), dark);
    m.cube(&t, v(-0.15, 0.24, -0.25), v(0.15, 0.46, 0.28), rgb(0x8F8B96));
    m.rod(&t, v(0.17, 0.30, 0.1), v(0.19, 0.38, 1.05), 0.05, 0.07, 6, rgb(0xC9C4CC));
    let h = t.then(&Tf::new(v(0.0, 0.0, -0.58), r.steer, 0.0, 0.0));
    for k in [-0.09f32, 0.09] {
        m.rod(&h, v(k, 0.98, 0.06), v(k, 0.36, -0.24), 0.03, 0.03, 5, rgb(0xC9C4CC));
        m.rod(&h, v(0.0, 1.00, 0.04), v(k * 4.6, 1.08, 0.16), 0.022, 0.022, 5, dark);
    }
    m.glow = if on { 1.0 } else { 0.1 };
    m.egg(&h, v(0.0, 0.86, -0.10), v(0.12, 0.12, 0.09), 8, 0.0, rgb(0xFFF3D6));
    m.glow = if !on { 0.1 } else if r.brake || r.hand { 1.0 } else { 0.35 };
    m.cube(&t, v(-0.09, 0.66, 1.10), v(0.09, 0.74, 1.15), rgb(0xFF2F3E));
    m.glow = 0.0;
}
/// Where a pet sits. Seat 0 drives.
pub fn seat(r: &Ride, bike: bool, role: u8) -> Tf {
    let q = match (bike, role) {
        (false, 0) => v(-0.48, 0.44, 0.34),
        (false, _) => v(0.48, 0.44, 0.34),
        (true, 0) => v(0.0, 0.80, 0.12),
        (true, _) => v(0.0, 0.82, 0.74),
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
        p.x.abs() < h && p.z.abs() < h || p.x.abs() < 7.2 || p.z.abs() < 7.2 || self.beside(p).1.abs() < WIDE + 0.5 || p.z < 0.0 && p.x.abs() < 22.0 && self.beside(p).1 > 0.0
    }
    /// How much light the street lamps throw on this spot, 0 to 1.
    pub fn lamplit(&self, p: V3) -> f32 {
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
    #[test]
    fn it_drives_brakes_turns_drifts_and_comes_back() {
        let mut r = Ride::default();
        go(&mut r, 3.0, 0.0, GAS);
        assert!(r.forward() > 15.0 && r.forward() < 28.0 && r.p.x.abs() < 0.01, "{}", r.forward());
        go(&mut r, 12.0, 0.0, GAS);
        assert!(r.forward() > 27.0 && r.forward() < 38.5);
        go(&mut r, 4.0, 0.0, BRAKE);
        assert!(r.forward() < 0.5 && r.forward() > -9.0);
        // Turning at town speed holds the road, and right is right.
        let mut r = Ride { v: v(0.0, 0.0, -11.0), ..Ride::default() };
        go(&mut r, 1.2, 1.0, 0);
        assert!(r.yaw > 0.5 && r.slip < 0.5, "yaw {} slip {}", r.yaw, r.slip);
        // The handbrake in a bend lets the rear go...
        let mut r = Ride { v: v(0.0, 0.0, -19.0), ..Ride::default() };
        go(&mut r, 0.25, 1.0, GAS);
        go(&mut r, 0.7, 1.0, HAND);
        let angle = turn(heading(r.v), r.yaw).abs();
        assert!(angle > 0.25 && angle < 1.5 && r.slip > 0.4, "angle {angle} slip {}", r.slip);
        println!("handbrake: {angle:.2} at {:.1}", r.speed());
        // ...and letting everything go catches it again.
        go(&mut r, 2.0, 0.0, GAS);
        let angle = turn(heading(r.v), r.yaw).abs();
        assert!(angle < 0.15, "still sliding at {angle}");
        // A long drift on the gas: it stays sideways without turning round.
        for bike in [false, true] {
            let mut r = Ride { v: v(0.0, 0.0, -18.0), ..Ride::default() };
            let (mut low, mut high) = (9.0f32, 0.0f32);
            for k in 0..60 * 5 {
                let b = if k < 35 { HAND } else { GAS };
                r.step(1.0 / 60.0, 1.0, b, bike, false);
                let a = turn(heading(r.v), r.yaw).abs();
                if k > 70 {
                    (low, high) = (low.min(a), high.max(a));
                }
            }
            println!("bike {bike}: drift between {low:.2} and {high:.2}, {:.1} m/s, slip {:.2}", r.speed(), r.slip);
            assert!(high < 1.3);
        }
    }
    #[test]
    fn nothing_leaves_the_city() {
        let w = World::build(2);
        assert!(w.solid.v.len() / 3 < 90_000, "{} triangles", w.solid.v.len() / 3);
        for i in 0..24 {
            let mut r = Ride { p: w.start, yaw: i as f32 * TAU / 24.0, ..Ride::default() };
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
        let w = World::build(2);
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
