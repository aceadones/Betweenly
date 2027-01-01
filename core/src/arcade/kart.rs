//! Heart Kart: three laps, drift for a boost, throw a heart to spin the other one out.
use super::*;

const N: usize = 360;
const HALF: f32 = 6.2;
const LAPS: i32 = 3;
const CTRL: [(f32, f32, f32); 14] = [
    (0.0, 0.0, 62.0), (0.0, 0.0, 22.0), (4.0, 0.6, -22.0), (26.0, 2.6, -52.0), (62.0, 4.2, -58.0), (88.0, 3.0, -34.0), (74.0, 1.0, -4.0),
    (46.0, 0.0, 6.0), (48.0, 0.0, 34.0), (84.0, 1.6, 46.0), (98.0, 3.2, 78.0), (72.0, 2.6, 104.0), (34.0, 0.8, 106.0), (6.0, 0.0, 94.0),
];

#[derive(Clone, Copy, Default)]
struct Kart {
    p: V3,
    h: f32,
    speed: f32,
    lean: f32,
    /// Distance along the track in samples, laps included.
    run: i32,
    boost: f32,
    spin: f32,
    drift: f32,
    throws: u8,
    hits: u8,
    /// Hundredths of a second, 0 while still racing.
    time: u16,
}

pub struct KartGame {
    me: usize,
    t: f32,
    mid: Vec<V3>,
    you: Kart,
    foe: Kart,
    foe_to: Kart,
    item: u8,
    boxes: Vec<(usize, f32, f32)>,
    heart_in: f32,
    heart_out: f32,
    seen_throws: u8,
    fresh: bool,
    held: u8,
    cam: V3,
    fx: u8,
}

fn track() -> Vec<V3> {
    let n = CTRL.len();
    let c = |i: usize| {
        let q = CTRL[i % n];
        v(q.0, q.1, q.2)
    };
    let mut fine = Vec::new();
    for i in 0..n {
        let (a, b, d, e) = (c(i + n - 1), c(i), c(i + 1), c(i + 2));
        for k in 0..60 {
            let t = k as f32 / 60.0;
            let q = (b * 2.0 + (d - a) * t + (a * 2.0 - b * 5.0 + d * 4.0 - e) * (t * t) + (b * 3.0 - a - d * 3.0 + e) * (t * t * t)) * 0.5;
            fine.push(q);
        }
    }
    // Evenly spaced samples, so "how far along" means the same thing everywhere.
    let total: f32 = (0..fine.len()).map(|i| (fine[(i + 1) % fine.len()] - fine[i]).len()).sum();
    let step = total / N as f32;
    let mut out = Vec::with_capacity(N);
    let (mut i, mut into) = (0usize, 0.0f32);
    for k in 0..N {
        let want = k as f32 * step;
        loop {
            let l = (fine[(i + 1) % fine.len()] - fine[i % fine.len()]).len();
            if into + l >= want || i > fine.len() {
                out.push(fine[i % fine.len()].lerp(fine[(i + 1) % fine.len()], ((want - into) / l.max(1e-4)).clamp(0.0, 1.0)));
                break;
            }
            into += l;
            i += 1;
        }
    }
    out
}

impl KartGame {
    pub fn new(me: usize, _seed: u32) -> KartGame {
        let mid = track();
        let mut boxes = Vec::new();
        for s in [52usize, 128, 205, 290] {
            for x in [-3.2, 0.0, 3.2] {
                boxes.push((s, x, 0.0));
            }
        }
        let mut g = KartGame {
            me, t: 0.0, mid, you: Kart::default(), foe: Kart::default(), foe_to: Kart::default(), item: 0, boxes,
            heart_in: 0.0, heart_out: 0.0, seen_throws: 0, fresh: true, held: 0, cam: V3::default(), fx: 0,
        };
        g.you = g.grid(me);
        g.foe = g.grid(1 - me);
        g.foe_to = g.foe;
        g.cam = g.you.p + v(0.0, 4.0, 9.0);
        g
    }
    fn grid(&self, who: usize) -> Kart {
        let side = if who == 0 { -2.4 } else { 2.4 };
        let (p, f) = (self.mid[2], self.fwd(2));
        Kart { p: p + v(-f.z, 0.0, f.x) * side, h: heading(f), run: 2, ..Kart::default() }
    }
    fn fwd(&self, i: usize) -> V3 {
        (self.mid[(i + 1) % N] - self.mid[(i + N - 1) % N]).norm()
    }
    /// The nearest point of the track, how far to the side of it, and the height of the road there.
    fn near(&self, p: V3, run: i32) -> (i32, f32, f32) {
        let mut best = (run, f32::MAX);
        for d in -10..=14 {
            let i = (run + d).rem_euclid(N as i32) as usize;
            let q = (p - self.mid[i]).flat();
            if q < best.1 {
                best = (run + d, q);
            }
        }
        let i = best.0.rem_euclid(N as i32) as usize;
        let f = self.fwd(i);
        let off = p - self.mid[i];
        let along = (off.x * f.x + off.z * f.z) / (self.mid[(i + 1) % N] - self.mid[i]).len();
        let y = lerp(self.mid[i].y, self.mid[if along >= 0.0 { (i + 1) % N } else { (i + N - 1) % N }].y, along.abs().min(1.0));
        (best.0, off.x * -f.z + off.z * f.x, y)
    }
    fn kart(&self, d: &mut Draw, k: &Kart, col: Col, trim: Col) {
        d.shadow(k.p + v(0.0, 0.06, 0.0), 1.9);
        let yaw = k.h + if k.spin > 0.0 { k.spin * 12.0 } else { k.lean * 0.42 };
        let at = At::full(k.p + v(0.0, 0.12, 0.0), yaw, 0.0, k.lean * 0.10, 1.15);
        d.boxy(&at, v(0.0, 0.42, 0.0), v(0.52, 0.17, 1.1), col);
        d.boxy(&at, v(0.0, 0.32, -1.18), v(0.34, 0.12, 0.35), col);
        d.boxy(&at, v(0.0, 0.26, -1.5), v(0.78, 0.05, 0.16), trim);
        d.boxy(&at, v(0.0, 0.62, 0.62), v(0.42, 0.32, 0.12), DARK);
        d.boxy(&at, v(0.0, 1.08, 1.05), v(0.82, 0.05, 0.22), trim);
        for s in [-1.0, 1.0] {
            d.boxy(&at, v(s * 0.6, 0.8, 1.05), v(0.05, 0.28, 0.14), DARK);
            d.boxy(&at, v(s * 0.64, 0.36, 0.05), v(0.16, 0.13, 0.55), trim);
            for z in [-0.92, 0.82] {
                d.drum(&at, v(s * 0.86, 0.32, z), 0.36, 0.36, 0.17, 10, true, DARK);
                d.drum(&at, v(s * 0.98, 0.32, z), 0.17, 0.17, 0.08, 6, true, GOLD);
            }
        }
        let seat = At::full(k.p + v(0.0, 0.62, 0.0) + dir(yaw) * -0.15, yaw, 0.0, k.lean * 0.10, 0.85);
        d.bear(&seat, col, k.lean);
        if k.boost > 0.0 {
            let l = 0.7 + (self.t * 40.0).sin() * 0.25;
            for s in [-0.3, 0.3] {
                d.drum(&At::full(at.at(v(s, 0.4, 1.25 + l * 0.5)), yaw, 1.571, 0.0, 1.0), V3::default(), 0.2, 0.02, l * 0.6, 6, false, GOLD);
            }
        }
        if k.drift > 0.35 {
            for s in [-0.86, 0.86] {
                d.blob(at.at(v(s, 0.0, 1.3)), 0.7, if k.drift > 0.9 { GOLD } else { ROSE }, 0.7);
            }
        }
    }
}

impl Game for KartGame {
    fn step(&mut self, dt: f32, inp: Input) {
        self.t += dt;
        let press = inp.buttons & !self.held;
        self.held = inp.buttons;
        let mut k = self.you;
        k.boost = (k.boost - dt).max(0.0);
        k.spin = (k.spin - dt).max(0.0);
        self.heart_out = (self.heart_out - dt).max(0.0);
        let (run, side, road) = self.near(k.p, k.run);
        let grass = side.abs() > HALF + 0.4;
        let racing = k.time == 0;
        let steer = if k.spin > 0.0 { 0.0 } else { inp.x };
        let drifting = inp.buttons & BTN_A != 0 && k.speed > 12.0 && racing && k.spin <= 0.0;
        if drifting && steer.abs() > 0.3 {
            k.drift += dt;
        } else {
            if !drifting && k.drift > 0.9 {
                k.boost = k.boost.max(1.0);
                self.fx |= FX_GOOD;
            }
            if !drifting {
                k.drift = 0.0;
            }
        }
        let mut top = if racing { 25.0 } else { 9.0 };
        if k.boost > 0.0 {
            top += 10.0;
        }
        if grass && k.boost <= 0.0 {
            top = 11.0;
        }
        if k.spin > 0.0 {
            top = 3.0;
        }
        // A gentle pull for whoever is behind, so a race stays a race.
        top += ((self.foe.run - k.run) as f32 * 0.03).clamp(0.0, 2.2);
        k.speed += (top - k.speed) * ease(if k.speed > top { 2.6 } else if k.boost > 0.0 { 3.0 } else { 0.95 }, dt);
        let grip = if drifting { 2.15 } else { 1.45 };
        k.h += steer * grip * dt * (k.speed / 14.0).clamp(0.0, 1.0);
        k.lean += (steer * if drifting { 1.5 } else { 0.7 } - k.lean) * ease(9.0, dt);
        k.p = k.p + dir(k.h) * (k.speed * dt);
        // A soft wall past the grass keeps everyone near the road.
        let limit = HALF + 4.5;
        if side.abs() > limit {
            let i = run.rem_euclid(N as i32) as usize;
            let f = self.fwd(i);
            k.p = k.p - v(-f.z, 0.0, f.x) * (side - limit * side.signum());
            k.h += turn(k.h, heading(f)) * ease(5.0, dt);
            k.speed *= 1.0 - 1.4 * dt;
        }
        let gap = k.p - self.foe.p;
        if gap.flat() < 1.9 && gap.y.abs() < 2.0 {
            k.p = k.p + v(gap.x, 0.0, gap.z).norm() * ((1.9 - gap.flat()) * 0.5);
        }
        k.p.y = lerp(k.p.y, road, ease(14.0, dt));
        k.run = run;
        for b in &mut self.boxes {
            b.2 = (b.2 - dt).max(0.0);
            let f = (self.mid[(b.0 + 1) % N] - self.mid[(b.0 + N - 1) % N]).norm();
            let at = self.mid[b.0] + v(-f.z, 0.0, f.x) * b.1;
            if b.2 <= 0.0 && (k.p - at).flat() < 1.9 {
                b.2 = 4.0;
                if self.item == 0 {
                    let behind = self.foe.run > k.run;
                    self.item = if (self.t * 7.3) as i32 % 3 != 0 && behind || (self.t * 5.1) as i32 % 2 == 0 { 2 } else { 1 };
                }
                self.fx |= FX_GOOD;
            }
        }
        if press & BTN_B != 0 && self.item != 0 && racing {
            if self.item == 1 {
                k.boost = 1.7;
            } else {
                k.throws = k.throws.wrapping_add(1);
                self.heart_out = 0.9;
            }
            self.item = 0;
            self.fx |= FX_TAP;
        }
        if self.heart_in > 0.0 {
            self.heart_in -= dt;
            if self.heart_in <= 0.0 && racing {
                k.spin = 1.1;
                k.boost = 0.0;
                k.drift = 0.0;
                k.hits = k.hits.wrapping_add(1);
                self.fx |= FX_HIT;
            }
        }
        if racing && k.run >= N as i32 * LAPS + 2 {
            k.time = ((self.t * 100.0) as u16).max(1);
            self.fx |= FX_GOOD;
        }
        self.you = k;

        let to = &mut self.foe_to;
        to.p = to.p + dir(to.h) * (to.speed * dt);
        let e = ease(10.0, dt);
        self.foe.p = self.foe.p.lerp(to.p, e);
        self.foe.h += turn(self.foe.h, to.h) * e;
        self.foe.lean = lerp(self.foe.lean, to.lean, e);
        self.foe.spin = (self.foe.spin - dt).max(0.0);
        let back = dir(self.you.h) * -7.4 + v(0.0, 3.7, 0.0);
        self.cam = self.cam.lerp(self.you.p + back, ease(7.0, dt));
    }
    fn draw(&self, d: &mut Draw) {
        self.kart(d, &self.you, RED, CREAM);
        self.kart(d, &self.foe, rgb(0x4E8FD8), GOLD);
        for b in &self.boxes {
            if b.2 > 0.0 {
                continue;
            }
            let f = self.fwd(b.0);
            let p = self.mid[b.0] + v(-f.z, 0.0, f.x) * b.1 + v(0.0, 1.3 + (self.t * 3.0 + b.1).sin() * 0.15, 0.0);
            d.heart(&At::new(p, self.t * 2.0), V3::default(), 0.75, 0.32, GOLD);
            d.shadow(p + v(0.0, -1.2, 0.0), 0.8);
        }
        let mut fly = |from: V3, to: V3, k: f32| {
            let p = from.lerp(to, k) + v(0.0, 1.2 + (k * 3.14).sin() * 3.0, 0.0);
            d.heart(&At::new(p, self.t * 9.0), V3::default(), 0.7, 0.3, ROSE);
        };
        if self.heart_in > 0.0 {
            fly(self.foe.p, self.you.p, 1.0 - self.heart_in / 0.9);
        }
        if self.heart_out > 0.0 {
            fly(self.you.p, self.foe.p, 1.0 - self.heart_out / 0.9);
        }
    }
    fn scene(&self, d: &mut Draw) {
        let ground = rgb(0x3E2A4E);
        let up = v(0.0, -400.0, 0.0);
        let (lo, hi, st) = (-130, 230, 24);
        for x in (lo..hi).step_by(st) {
            for z in (lo..hi).step_by(st) {
                let (x, z, s) = (x as f32, z as f32, st as f32);
                let c = mix(ground, rgb(0x4C335C), ((x * 0.13).sin() * (z * 0.17).cos() + 1.0) * 0.5);
                d.quad(v(x, -0.25, z), v(x + s, -0.25, z), v(x + s, -0.25, z + s), v(x, -0.25, z + s), up, c);
            }
        }
        for i in 0..N {
            let j = (i + 1) % N;
            let (fi, fj) = (self.fwd(i), self.fwd(j));
            let (ri, rj) = (v(-fi.z, 0.0, fi.x), v(-fj.z, 0.0, fj.x));
            let (a, b) = (self.mid[i], self.mid[j]);
            let road = if (i / 6) % 2 == 0 { rgb(0x6B4A66) } else { rgb(0x644560) };
            d.quad(a - ri * HALF, a + ri * HALF, b + rj * HALF, b - rj * HALF, up, road);
            let curb = if (i / 3) % 2 == 0 { RED } else { CREAM };
            for s in [-1.0, 1.0] {
                let (q, h) = (v(0.0, 0.07, 0.0), HALF + 0.7);
                d.quad(a + ri * (s * HALF) + q, a + ri * (s * h) + q, b + rj * (s * h) + q, b + rj * (s * HALF) + q, up, curb);
                d.quad(a + ri * (s * h) + q, b + rj * (s * h) + q, b + rj * (s * (HALF + 5.5)) - v(0.0, b.y + 0.24, 0.0), a + ri * (s * (HALF + 5.5)) - v(0.0, a.y + 0.24, 0.0), up, ground);
            }
            if (i / 4) % 2 == 0 {
                let q = v(0.0, 0.04, 0.0);
                d.quad(a - ri * 0.12 + q, a + ri * 0.12 + q, b + rj * 0.12 + q, b - rj * 0.12 + q, up, CREAM);
            }
        }
        // Start line and its heart arch.
        let (p, f) = (self.mid[5], self.fwd(5));
        let r = v(-f.z, 0.0, f.x);
        for i in 0..12 {
            for j in 0..2 {
                let a = p + r * (-HALF + i as f32 * HALF / 6.0) + f * (j as f32 * 0.9) + v(0.0, 0.06, 0.0);
                d.quad(a, a + r * (HALF / 6.0), a + r * (HALF / 6.0) + f * 0.9, a + f * 0.9, up, if (i + j) % 2 == 0 { CREAM } else { DARK });
            }
        }
        for s in [-1.0, 1.0] {
            d.drum(&At::new(p + r * (s * (HALF + 1.2)), 0.0), v(0.0, 3.2, 0.0), 0.35, 0.28, 3.4, 8, false, GOLD);
        }
        let arch = At::new(p + v(0.0, 6.6, 0.0), heading(f));
        d.boxy(&arch, V3::default(), v(HALF + 1.4, 0.5, 0.3), RED);
        d.heart(&arch, v(0.0, 0.3, 0.0), 1.5, 0.6, GOLD);
        let mut rng = Rng::new(27);
        let mut left = 130;
        for _ in 0..900 {
            let q = v(rng.range(-60.0, 160.0), 0.0, rng.range(-110.0, 160.0));
            let far = self.mid.iter().step_by(3).map(|m| (*m - q).flat()).fold(f32::MAX, f32::min);
            if far < HALF + 8.0 {
                continue;
            }
            let s = rng.range(0.9, 1.9);
            let at = At::full(q + v(0.0, -0.25, 0.0), rng.range(0.0, 6.0), 0.0, 0.0, s);
            d.drum(&at, v(0.0, 0.6, 0.0), 0.28, 0.2, 0.7, 6, false, WINE);
            match rng.next() % 4 {
                0 => d.heart(&at, v(0.0, 2.9, 0.0), 1.7, 0.7, ROSE),
                1 => d.ball(&at, v(0.0, 2.6, 0.0), v(1.5, 1.6, 1.5), rgb(0xC8577E)),
                _ => {
                    d.drum(&at, v(0.0, 2.0, 0.0), 1.5, 0.5, 0.9, 7, false, rgb(0x7A3560));
                    d.drum(&at, v(0.0, 3.4, 0.0), 1.05, 0.0, 0.9, 7, false, rgb(0x95446F));
                }
            }
            left -= 1;
            if left == 0 {
                break;
            }
        }
        for i in 0..16 {
            let a = i as f32 / 16.0 * 6.283;
            let q = v(48.0 + a.cos() * 175.0, -2.0, 24.0 + a.sin() * 175.0);
            let h = 22.0 + rng.range(0.0, 26.0);
            d.drum(&At::new(q, a), v(0.0, h * 0.5, 0.0), 34.0, 3.0, h * 0.5, 6, false, rgb(0x57305F));
        }
    }
    fn camera(&self, aspect: f32) -> (V3, V3, f32) {
        let fov = if aspect < 1.0 { 1.25 } else { 1.0 };
        (self.cam, self.you.p + dir(self.you.h) * 7.0 + v(0.0, 1.2, 0.0), fov + if self.you.boost > 0.0 { 0.1 } else { 0.0 })
    }
    fn look(&self) -> Look {
        Look { top: rgb(0x2B1546), low: rgb(0xE8718C), fog: 0.0062 }
    }
    fn pack(&self, w: &mut Wr) {
        let k = &self.you;
        w.f(k.p.x, 320.0);
        w.f(k.p.y, 40.0);
        w.f(k.p.z, 320.0);
        w.f(turn(0.0, k.h), 3.2);
        w.f(k.speed, 60.0);
        w.f(k.lean, 2.0);
        w.u16(k.run.max(0) as u16);
        w.u8((k.boost > 0.0) as u8 | ((k.spin > 0.0) as u8) << 1 | ((k.drift > 0.35) as u8) << 2 | ((k.drift > 0.9) as u8) << 3);
        w.u8(k.throws);
        w.u16(k.time);
    }
    fn unpack(&mut self, r: &mut Rd) {
        let mut k = Kart { p: v(r.f(320.0), r.f(40.0), r.f(320.0)), h: r.f(3.2), speed: r.f(60.0), lean: r.f(2.0), ..Kart::default() };
        k.run = r.u16() as i32;
        let f = r.u8();
        k.throws = r.u8();
        k.time = r.u16();
        if self.fresh {
            self.fresh = false;
            self.seen_throws = k.throws;
        }
        if k.throws != self.seen_throws {
            self.seen_throws = k.throws;
            self.heart_in = 0.9;
        }
        self.foe.boost = (f & 1) as f32;
        if f & 2 != 0 {
            self.foe.spin = self.foe.spin.max(0.3);
        }
        self.foe.drift = if f & 8 != 0 { 1.0 } else if f & 4 != 0 { 0.5 } else { 0.0 };
        self.foe.run = k.run;
        self.foe.time = k.time;
        self.foe_to = k;
    }
    fn outcome(&self) -> Option<Outcome> {
        let (a, b) = (self.you.time, self.foe.time);
        match (a, b) {
            (0, 0) => None,
            (0, _) => Some(Outcome::Lose),
            (_, 0) => Some(Outcome::Win),
            _ if a == b => Some(Outcome::Draw),
            _ => Some(if a < b { Outcome::Win } else { Outcome::Lose }),
        }
    }
    fn hud(&self) -> Hud {
        let lap = |r: i32| (r / N as i32 + 1).clamp(1, LAPS) as f32;
        Hud { mine: lap(self.you.run), theirs: lap(self.foe.run), a: self.item as f32, b: if self.you.run >= self.foe.run { 1.0 } else { 2.0 }, c: self.you.speed * 4.0 }
    }
    fn fx(&mut self) -> u8 {
        core::mem::take(&mut self.fx)
    }
    fn think(&self, level: f32) -> Input {
        let k = &self.you;
        let i = (k.run + 9 + (k.speed * 0.22) as i32).rem_euclid(N as i32) as usize;
        let f = self.fwd(i);
        let lane = (self.t * 0.37 + self.me as f32 * 2.0).sin() * 2.6;
        let want = heading(self.mid[i] + v(-f.z, 0.0, f.x) * lane - k.p);
        let x = (turn(k.h, want) * 2.6).clamp(-1.0, 1.0);
        let drift = level > 0.5 && x.abs() > 0.75 && k.drift < 1.0;
        let toss = self.item != 0 && (self.t * 0.8).fract() < 0.05;
        Input { x: x * (0.75 + level * 0.25), y: 0.0, buttons: if drift { BTN_A } else { 0 } | if toss { BTN_B } else { 0 } }
    }
}
