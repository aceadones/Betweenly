//! Hangout: no winning and no losing, just a place to be together. Walk, sit, swing, swim and hug.
//!
//! Each phone moves its own character. The time of day and the weather come from the clock, so both phones see the
//! same sky without sending anything.
use super::draw::{mix, rgb, Col, Draw};
use super::math::*;
use super::mesh::{Mesh, Tf};
use super::pet::{self, Look as Pet, Pose};
use super::wire::{Rd, Wr};
use super::world::*;
use super::*;
use core::cell::Cell;
use core::f32::consts::{PI, TAU};

const GRAV: f32 = -19.0;
const WALK: f32 = 4.3;
const STEP_UP: f32 = 0.52;
const TALL: f32 = 1.45;
const WIDE: f32 = 0.32;
const HUG: f32 = 4.0;
/// Seconds of silence after which the partner is taken out of the scene.
const GONE: f32 = 5.0;
const DAY: f64 = 720.0;

#[derive(Clone, Copy, Default)]
struct Body {
    p: V3,
    yaw: f32,
    speed: f32,
    step: f32,
    /// 0 = on foot, otherwise the seat's number plus one.
    seat: u8,
    swing: f32,
    hug: f32,
    wave: f32,
    look: Pet,
    swim: bool,
    air: bool,
}

/// What the light looks like right now.
#[derive(Clone, Copy, Default)]
pub struct Sky {
    pub sun: V3,
    pub sun_col: Col,
    pub zenith: Col,
    pub horizon: Col,
    pub night: f32,
    pub wind: f32,
    pub rain: f32,
    pub time: f32,
}

pub struct Home {
    pub world: World,
    me: Body,
    foe: Body,
    foe_to: V3,
    foe_yaw: f32,
    foe_age: f32,
    vel: V3,
    spin: f32,
    yaw: f32,
    pitch: f32,
    dist: f32,
    eye: V3,
    aim: V3,
    t: f32,
    held: u8,
    fx: u8,
    clock: f64,
    /// 0 = the real cycle, 1 = noon, 2 = sunset, 3 = night. Whoever changed it last decides for both.
    mode: u8,
    mode_seq: u8,
    hour: f32,
    wind: f32,
    rain: f32,
    chase: f32,
    fixed: Option<(f32, f32)>,
    view: Cell<[f32; 16]>,
}

fn now() -> f64 {
    std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0.0, |d| d.as_secs_f64())
}
/// 0..0.72 is day (sunrise to sunset), the rest is night.
fn hour(mode: u8, clock: f64) -> f32 {
    match mode {
        1 => 0.24,
        2 => 0.645,
        3 => 0.86,
        _ => ((clock / DAY) % 1.0) as f32,
    }
}
/// Wind and rain for this moment. The weather changes every two minutes.
fn weather(clock: f64) -> (f32, f32) {
    let slot = (clock / 120.0).floor();
    let mut r = Rng::new((slot as i64 % 1_000_003) as u32 + 17);
    r.next();
    match r.f() {
        x if x < 0.45 => (0.35, 0.0),
        x if x < 0.78 => (1.0, 0.0),
        x if x < 0.90 => (0.6, 1.0),
        _ => (0.12, 0.0),
    }
}

impl Home {
    pub fn new(look: Pet) -> Home {
        let clock = now();
        let (wind, rain) = weather(clock);
        let p = v(1.6, DECK, 4.6);
        Home {
            world: World::build(), me: Body { p, yaw: 0.0, look, ..Default::default() }, foe: Body::default(), foe_to: p, foe_yaw: 0.0, foe_age: 99.0,
            vel: V3::default(), spin: 0.0, yaw: -0.12, pitch: 0.16, dist: 6.0, eye: p + v(0.0, 2.5, 6.0), aim: p, t: 0.0, held: 0, fx: 0, clock, mode: 0, mode_seq: 0,
            hour: hour(0, clock), wind, rain, chase: 0.0, fixed: None, view: Cell::new([0.0; 16]),
        }
    }
    pub fn here(&self) -> bool {
        self.foe_age < GONE
    }
    /// The app's own messages: 1 turn the camera, 2 tap at a place on the screen (-1..1), 3 hug, 4 next sky, 5 wave, 6 sky to `a`, 7 and 8 stand at a, b downstairs or upstairs, 9 keep wind a and rain b (7 to 9 are for tests).
    pub fn ask(&mut self, op: i32, a: f32, b: f32) -> i32 {
        if !a.is_finite() || !b.is_finite() {
            return 0;
        }
        match op {
            1 => {
                self.yaw = (self.yaw + a).rem_euclid(TAU);
                self.pitch = (self.pitch + b).clamp(-0.35, 1.15);
            }
            2 => {
                let Some((x, y, w)) = self.screen(self.foe.p + v(0.0, 0.8, 0.0)) else { return 0 };
                let r = (2.2 / w).clamp(0.12, 0.6);
                return (self.here() && (a - x).abs() < r * 1.3 && (b - y).abs() < r) as i32;
            }
            3 if self.here() => {
                self.chase = 2.6;
                return 1;
            }
            4 => {
                self.mode = (self.mode + 1) % 4;
                self.mode_seq = self.mode_seq.wrapping_add(1);
            }
            5 => self.me.wave = 2.0,
            6 => {
                self.mode = (a as i32).clamp(0, 3) as u8;
                self.hour = hour(self.mode, self.clock);
                self.mode_seq = self.mode_seq.wrapping_add(1);
            }
            7 | 8 => {
                self.me.seat = 0;
                self.me.p = v(a, if op == 7 { DECK + 0.3 } else { UPPER + 0.3 }, b);
                self.me.p.y = self.floor(self.me.p).0;
            }
            9 => {
                self.fixed = Some((a.clamp(0.0, 1.0), b.clamp(0.0, 1.0)));
                (self.wind, self.rain) = (a.clamp(0.0, 1.0), b.clamp(0.0, 1.0));
            }
            _ => {}
        }
        self.mode as i32
    }
    /// Where a point is on the screen (-1..1), and how far away. None when it is behind the camera.
    fn screen(&self, p: V3) -> Option<(f32, f32, f32)> {
        let m = self.view.get();
        let f = |r: usize| m[r] * p.x + m[4 + r] * p.y + m[8 + r] * p.z + m[12 + r];
        let w = f(3);
        (w > 0.3).then(|| (f(0) / w, f(1) / w, w))
    }

    /// The highest thing under your feet, and whether it is garden.
    fn floor(&self, p: V3) -> (f32, bool) {
        let house = p.x > -15.0 && p.x < 12.0 && p.z > -9.0 && p.z < 6.0;
        let mut y = if house { -1.15 } else { ground(p.x, p.z) };
        let mut soft = !house;
        for b in &self.world.blocks {
            if p.x > b.a.x - 0.12 && p.x < b.b.x + 0.12 && p.z > b.a.z - 0.12 && p.z < b.b.z + 0.12 && b.b.y <= p.y + STEP_UP && b.b.y > y {
                y = b.b.y;
                soft = false;
            }
        }
        (y, soft)
    }
    fn push_out(&self, p: &mut V3) {
        for _ in 0..2 {
            for b in &self.world.blocks {
                if b.b.y <= p.y + STEP_UP || b.a.y >= p.y + TALL {
                    continue;
                }
                let near = v(p.x.clamp(b.a.x, b.b.x), 0.0, p.z.clamp(b.a.z, b.b.z));
                let d = v(p.x - near.x, 0.0, p.z - near.z);
                let l = d.flat();
                if l >= WIDE {
                    continue;
                }
                if l > 1e-4 {
                    *p = *p + d * ((WIDE - l) / l);
                } else {
                    // Inside: leave through the nearest side.
                    let gaps = [(p.x - b.a.x, v(-1.0, 0.0, 0.0)), (b.b.x - p.x, v(1.0, 0.0, 0.0)), (p.z - b.a.z, v(0.0, 0.0, -1.0)), (b.b.z - p.z, v(0.0, 0.0, 1.0))];
                    let g = gaps.iter().fold(gaps[0], |a, b| if b.0 < a.0 { *b } else { a });
                    *p = *p + g.1 * (g.0 + WIDE);
                }
            }
        }
        p.x = p.x.clamp(-21.5, 21.8);
        p.z = p.z.clamp(-14.3, 23.0);
    }
    fn free_seat(&self) -> Option<usize> {
        let mut best = (1.75f32, None);
        for (i, s) in self.world.seats.iter().enumerate() {
            let d = s.p - self.me.p;
            let l = d.flat();
            if d.y.abs() < 1.1 && l < best.0 && !(self.here() && self.foe.seat as usize == i + 1) {
                best = (l, Some(i));
            }
        }
        best.1
    }
    fn stand(&mut self) {
        let Some(s) = self.world.seats.get((self.me.seat as usize).wrapping_sub(1)) else { return };
        let mut p = s.p + dir(s.yaw) * if s.rest == Rest::Chair { 0.85 } else { 1.1 };
        // Up first, then down onto whatever is there.
        p.y = s.p.y + 0.1;
        self.me.seat = 0;
        self.push_out(&mut p);
        p.y = p.y.max(self.floor(p).0);
        self.me.p = p;
        self.vel = V3::default();
    }
    /// 0 jump, 1 sit, 2 swing, 3 stand up
    fn action(&self) -> u8 {
        if self.me.seat > 0 {
            return 3;
        }
        match self.free_seat() {
            Some(i) if self.world.seats[i].rest == Rest::Chair => 1,
            Some(_) => 2,
            None => 0,
        }
    }
    fn hearts(&self) -> bool {
        self.me.hug > 0.0 && self.here() && self.foe.hug > 0.0
    }

    pub fn sky(&self) -> Sky {
        let h = self.hour;
        let a = if h < 0.72 { PI * (1.0 - (1.0 - h / 0.72).powf(1.5)) } else { PI + PI * (h - 0.72) / 0.28 };
        let mut sun = v(0.30, a.sin() * 0.9, a.cos()).norm();
        let up = a.sin();
        let day = ((up + 0.10) / 0.35).clamp(0.0, 1.0);
        let gold = (1.0 - ((up - 0.12) / 0.38).abs()).clamp(0.0, 1.0).max(if up > -0.15 && up < 0.12 { 1.0 - (0.12 - up) / 0.27 } else { 0.0 });
        let night = 1.0 - day;
        let mut zenith = mix(mix(rgb(0x0A1030), rgb(0x2F7FD6), day), rgb(0x5A6FB8), gold * 0.55);
        let mut horizon = mix(mix(rgb(0x1E2450), rgb(0xBFE3F2), day), rgb(0xFFB070), gold * 0.85);
        let mut sun_col = mix([1.42, 1.34, 1.16], [1.80, 1.00, 0.44], gold);
        let k = ((up + 0.03) / 0.12).clamp(0.0, 1.0);
        sun_col = sun_col.map(|c| c * k);
        if up < -0.03 {
            // At night the same light is the moon's.
            sun = v(0.45, 0.72, -0.52).norm();
            let m = ((-0.03 - up) / 0.12).clamp(0.0, 1.0);
            sun_col = [0.20 * m, 0.27 * m, 0.46 * m];
        }
        let grey = self.rain * 0.7;
        let dull = 0.25 + 0.5 * day;
        zenith = mix(zenith, [dull * 0.62, dull * 0.68, dull * 0.78], grey);
        horizon = mix(horizon, [dull * 0.88, dull * 0.88, dull * 0.92], grey);
        sun_col = sun_col.map(|c| c * (1.0 - self.rain * 0.72));
        Sky { sun, sun_col, zenith, horizon, night, wind: self.wind, rain: self.rain, time: self.t }
    }
    /// The point the shadows are centred on.
    pub fn centre(&self) -> V3 {
        self.me.p
    }
    pub fn eye(&self) -> (V3, V3) {
        (self.eye, self.aim)
    }

    // ------------------------------------------------------------- drawing

    /// Everything that moves and has light on it.
    pub fn bodies(&self, m: &mut Mesh) {
        let (ta, tb) = (self.swing_of(0), self.swing_of(1));
        for (i, a) in [ta, tb].into_iter().enumerate() {
            let top = SWINGS[i];
            let seat = top + v(0.0, -a.cos() * SWING_LEN, -a.sin() * SWING_LEN);
            let t = Tf::new(seat, 0.0, a, 0.0);
            m.cube(&t, v(-0.42, -0.07, -0.19), v(0.42, 0.0, 0.19), rgb(0xA8714C));
            for x in [-0.36, 0.36] {
                m.rod(&Tf::ID, top + v(x, 0.0, 0.0), t.at(v(x, -0.03, 0.0)), 0.022, 0.022, 5, rgb(0xE9D3AE));
            }
        }
        // My own character hides when the camera has no room behind it.
        if (self.eye - (self.me.p + v(0.0, 0.9, 0.0))).len() > 1.0 {
            self.pet(m, &self.me, self.pose_of(&self.me), false);
        }
        if self.here() {
            self.pet(m, &self.foe, self.pose_of(&self.foe), self.foe.look.skin == self.me.look.skin);
        }
    }
    fn swing_of(&self, i: usize) -> f32 {
        let on = |b: &Body| b.seat > 0 && self.world.seats.get(b.seat as usize - 1).is_some_and(|s| s.rest == Rest::Swing(i));
        if on(&self.me) {
            self.me.swing
        } else if self.here() && on(&self.foe) {
            self.foe.swing
        } else {
            (self.t * 1.3 + i as f32 * 2.0).sin() * 0.05 * (0.4 + self.wind)
        }
    }
    fn pose_of(&self, b: &Body) -> (V3, f32, f32, bool) {
        let Some(s) = self.world.seats.get((b.seat as usize).wrapping_sub(1)) else { return (b.p, b.yaw, 0.0, false) };
        match s.rest {
            Rest::Chair => (s.p, s.yaw, s.lean, true),
            Rest::Swing(i) => {
                let a = b.swing;
                (SWINGS[i] + v(0.0, -a.cos() * SWING_LEN, -a.sin() * SWING_LEN), s.yaw, a, true)
            }
        }
    }
    /// The pet you picked, with what it wears, bent for what it is doing right now.
    fn pet(&self, m: &mut Mesh, b: &Body, (p, yaw, lean, sit): (V3, f32, f32, bool), twin: bool) {
        let run = (b.speed / WALK).clamp(0.0, 1.0);
        let (s, c) = b.step.sin_cos();
        let hug = (b.hug * 3.0).min((HUG - b.hug) * 4.0).clamp(0.0, 1.0);
        let bob = if sit { -0.14 } else { s.abs() * 0.075 * run };
        let sink = if b.swim { -0.62 + (self.t * 1.9).sin() * 0.05 } else { 0.0 };
        let at = Tf::new(p + v(0.0, sink, 0.0), yaw, lean - run * 0.10 - hug * 0.10, c * 0.05 * run).then(&Tf::new(v(0.0, bob, 0.0), 0.0, 0.0, 0.0));
        let mut q = Pose::rest(self.t, b.look.skin);
        if hug > 0.6 {
            q.eyes = 0.1;
        }
        // Ears lag a little behind the steps.
        q.ears = -run * 0.28 + (b.step * 2.0).cos() * 0.07 * run + (self.t * 1.1).sin() * 0.02;
        q.sit = sit;
        // The ropes of a swing are held with both hands.
        let hold = if b.seat > 0 && self.world.seats.get(b.seat as usize - 1).is_some_and(|s| s.rest != Rest::Chair) { 1.0 } else { 0.0 };
        for (i, k) in [-1.0f32, 1.0].into_iter().enumerate() {
            let wave = if i == 1 { b.wave.clamp(0.0, 1.0) } else { 0.0 };
            let swing = s * k * 0.55 * run + if b.swim { (self.t * 3.0 + k).sin() * 0.5 } else { 0.0 };
            q.arm[i] = (swing - hug * 1.45 - hold * 0.5, 0.30 + wave * (2.1 + (self.t * 11.0).sin() * 0.28) + hold * 1.9 - hug * 0.25);
            q.leg[i] = ((c * k).max(0.0) * 0.14 * run + if b.air { 0.05 } else { 0.0 }, s * k * 0.24 * run);
        }
        let from = m.v.len();
        pet::build(m, &at, &b.look, &q, twin);
        // The sun here is far brighter than the light on the pet page: deeper colours keep the fur from bleaching.
        for x in &mut m.v[from..] {
            for c in &mut x.c[..3] {
                let k = *c as f32 / 255.0;
                *c = (k * (0.30 + 0.70 * k) * 255.0) as u8;
            }
        }
    }

    /// Petals, rain, wind, hearts and sparkles: see-through and drawn last. `right` and `up` face the camera.
    pub fn air(&self, m: &mut Mesh, right: V3, up: V3) {
        let wd = v(0.86, 0.0, 0.51);
        let speed = 0.7 + self.wind * 2.6;
        // Petals from the tree drift with the wind.
        let pinks = [rgb(0xFBB6CB), rgb(0xF58FB0), rgb(0xFFD9E3), rgb(0xE4587A)];
        let n = 26 + (self.wind * 40.0) as usize;
        for i in 0..n {
            let f = i as f32;
            let life = 9.0;
            let t = (self.t * (0.75 + (f * 0.37).sin().abs() * 0.4) + f * 1.37) % life;
            let s = v(8.0 + (f * 2.71).sin().abs() * 8.5, 7.6 + (f * 1.3).sin() * 1.2, 11.8 + (f * 3.77).cos().abs() * 6.4);
            let q = s + wd * (t * speed) + v((t * 2.2 + f).sin() * 0.5, -t * 0.85, (t * 1.7 + f * 2.0).cos() * 0.4);
            if q.y < ground(q.x, q.z) + 0.03 {
                continue;
            }
            let (a, b) = (t * 3.1 + f, t * 2.3 + f * 1.7);
            let e = v(a.cos(), a.sin() * 0.6, b.sin()).norm() * 0.085;
            let g = v(-b.sin(), b.cos() * 0.5, a.cos()).norm() * 0.060;
            let fade = (t * 2.0).min((life - t) * 1.5).clamp(0.0, 1.0);
            m.flat([q - e, q + g, q + e], pinks[i % 4], [fade; 3]);
            m.flat([q - e, q + e, q - g], pinks[i % 4], [fade; 3]);
        }
        // Wind you can see: a few thin lines that curl once and fade.
        let lines = if self.wind > 0.7 { 4 } else if self.wind > 0.25 { 2 } else { 0 };
        for i in 0..lines {
            let f = i as f32;
            let every = 5.5 + f * 1.9;
            let turn = ((self.t + f * 2.7) / every).floor();
            let t = (self.t + f * 2.7) % every / 2.8;
            if t > 1.0 {
                continue;
            }
            let h = (turn * 12.9 + f * 7.3).sin();
            let base = self.me.p + v(h * 7.0, 2.0 + (h * 9.0).sin().abs() * 2.6, (turn * 4.1 + f).cos() * 7.0) - wd * 7.0;
            let at = |u: f32| {
                let c = ((u - 0.55) / 0.22).clamp(0.0, 1.0);
                let a = c * TAU;
                base + wd * (u * 15.0 - c * 15.0 * 0.22 + a.sin() * 0.55) + v(0.0, (1.0 - a.cos()) * 0.55 + (u * 7.0).sin() * 0.22, 0.0)
            };
            let parts = 46;
            for k in 0..parts {
                let u = t * 1.45 - 0.45 + 0.45 * k as f32 / parts as f32;
                if !(0.0..1.0).contains(&u) {
                    continue;
                }
                let (p, q) = (at(u), at(u + 0.45 / parts as f32));
                let d = (q - p).norm();
                let w = d.cross((self.eye - p).norm()).norm() * 0.020;
                let a = |x: f32| (x * (1.0 - x) * 4.0).clamp(0.0, 1.0) * 0.55 * (1.0 - u).min(u).mul_add(6.0, 0.0).clamp(0.0, 1.0);
                let (a0, a1) = (a(k as f32 / parts as f32), a((k + 1) as f32 / parts as f32));
                m.flat([p - w, p + w, q + w], rgb(0xFFFFFF), [a0, a0, a1]);
                m.flat([p - w, q + w, q - w], rgb(0xFFFFFF), [a0, a1, a1]);
            }
        }
        if self.rain > 0.05 {
            for i in 0..260 {
                let f = i as f32;
                let (x, z) = ((f * 12.9898).sin() * 43758.547, (f * 78.233).sin() * 24634.63);
                let (x, z) = (self.eye.x + (x - x.floor() - 0.5) * 26.0, self.eye.z + (z - z.floor() - 0.5) * 26.0);
                let y = 11.0 - (self.t * 13.0 + f * 0.731) % 12.0 + self.me.p.y.max(0.0);
                if x > -15.4 && x < 3.2 && z > -8.4 && z < 4.3 && y < 7.2 {
                    continue;
                }
                let p = v(x, y, z);
                let q = p + v(0.07, 0.55, 0.04);
                let a = self.rain * 0.34;
                m.flat([p - right * 0.008, p + right * 0.008, q], rgb(0xDDEBFA), [a, a, 0.0]);
            }
        }
        // Fireflies near the tree on a dry night.
        let night = self.sky().night * (1.0 - self.rain);
        if night > 0.5 {
            for i in 0..22 {
                let f = i as f32;
                let p = v(11.0 + (self.t * 0.21 + f * 1.9).sin() * 7.0, 1.2 + (self.t * 0.5 + f).sin() * 0.7, 12.0 + (self.t * 0.17 + f * 2.7).cos() * 6.0);
                self.glow(m, p, 0.16, rgb(0xFFE38A), night * (0.5 + 0.5 * (self.t * 2.0 + f * 3.0).sin()), right, up);
            }
        }
        if self.hearts() {
            let mid = (self.me.p + self.foe.p) * 0.5 + v(0.0, 1.55, 0.0);
            self.glow(m, mid - v(0.0, 0.25, 0.0), 1.2, rgb(0xFF8FB0), 0.26, right, up);
            for i in 0..9 {
                let f = i as f32;
                let t = (self.t * 0.55 + f * 0.111) % 1.0;
                let p = mid + right * ((f * 2.3).sin() * 0.75 + (t * 6.0 + f).sin() * 0.1) + v(0.0, t * 1.7, 0.0);
                self.heart(m, p, 0.13 + 0.07 * (f * 1.7).sin().abs(), [rgb(0xFF4F74), rgb(0xFF9AB4), rgb(0xFFD2DE)][i % 3], (1.0 - t) * (t * 8.0).min(1.0), right, up);
            }
        }
        // Rings on the water around a swimmer.
        for b in [&self.me, &self.foe] {
            if b.swim && (core::ptr::eq(b, &self.me) || self.here()) {
                for k in 0..3 {
                    let t = (self.t * 0.6 + k as f32 / 3.0) % 1.0;
                    let y = if b.p.z > -9.5 { POOL_Y } else { SEA } + 0.05;
                    self.ring(m, v(b.p.x, y, b.p.z), 0.42 + t * 0.95, (1.0 - t) * 0.5);
                }
            }
        }
    }
    fn ring(&self, m: &mut Mesh, c: V3, r: f32, a: f32) {
        for i in 0..20 {
            let p = |i: usize, r: f32| {
                let (s, k) = (i as f32 / 20.0 * TAU).sin_cos();
                c + v(k * r, 0.0, s * r)
            };
            m.flat([p(i, r), p(i + 1, r), p(i + 1, r + 0.06)], rgb(0xFFFFFF), [a; 3]);
            m.flat([p(i, r), p(i + 1, r + 0.06), p(i, r + 0.06)], rgb(0xFFFFFF), [a; 3]);
        }
    }
    fn glow(&self, m: &mut Mesh, p: V3, r: f32, col: Col, a: f32, right: V3, up: V3) {
        for i in 0..12 {
            let q = |i: usize| {
                let (s, k) = (i as f32 / 12.0 * TAU).sin_cos();
                p + right * (k * r) + up * (s * r)
            };
            m.flat([p, q(i), q(i + 1)], col, [a, 0.0, 0.0]);
        }
    }
    fn heart(&self, m: &mut Mesh, c: V3, s: f32, col: Col, a: f32, right: V3, up: V3) {
        let p = |i: usize| {
            let t = i as f32 / 16.0 * TAU;
            let y = (13.0 * t.cos() - 5.0 * (2.0 * t).cos() - 2.0 * (3.0 * t).cos() - (4.0 * t).cos()) / 17.0;
            c + right * (t.sin().powi(3) * s) + up * (y * s)
        };
        for i in 0..16 {
            m.flat([c, p(i), p(i + 1)], col, [a; 3]);
        }
    }
}

impl Game for Home {
    fn step(&mut self, dt: f32, inp: Input) {
        self.t += dt;
        // The clock is read now and then, and counted on in between.
        self.clock += dt as f64;
        if (self.t * 60.0) as u32 % 600 == 0 {
            self.clock = now();
        }
        let goal = hour(self.mode, self.clock);
        let gap = (goal - self.hour + 0.5).rem_euclid(1.0) - 0.5;
        self.hour = (self.hour + gap * ease(0.9, dt)).rem_euclid(1.0);
        let (w, r) = self.fixed.unwrap_or_else(|| weather(self.clock));
        self.wind = lerp(self.wind, w, ease(0.25, dt));
        self.rain = lerp(self.rain, r, ease(0.3, dt));

        let press = inp.buttons & !self.held;
        self.held = inp.buttons;
        let pull = (inp.x * inp.x + inp.y * inp.y).sqrt().min(1.0);
        self.me.hug = (self.me.hug - dt).max(0.0);
        self.me.wave = (self.me.wave - dt).max(0.0);
        // A push on the stick ends a hug, but not the first moment of it.
        if pull > 0.3 && self.me.hug > 0.0 && self.me.hug < HUG - 0.7 {
            self.me.hug = 0.0;
        }

        if press & BTN_A != 0 {
            match self.action() {
                3 => {
                    self.stand();
                    self.fx |= FX_TAP;
                }
                1 | 2 => {
                    self.me.seat = self.free_seat().map_or(0, |i| i as u8 + 1);
                    (self.me.swing, self.spin, self.chase, self.me.hug) = (0.0, 0.0, 0.0, 0.0);
                    self.fx |= FX_LAND | FX_TAP;
                }
                _ if !self.me.air => {
                    self.vel.y = if self.me.swim { 6.4 } else { 6.9 };
                    self.me.air = true;
                    self.fx |= FX_TAP;
                }
                _ => {}
            }
        }
        if self.chase > 0.0 && self.here() && self.me.hug <= 0.0 {
            self.chase -= dt;
            if self.me.seat > 0 {
                self.stand();
            }
            if (self.foe.p - self.me.p).len() < 1.25 {
                self.chase = 0.0;
                self.me.hug = HUG;
                self.fx |= FX_GOOD;
            }
        }
        if let Some(s) = self.world.seats.get((self.me.seat as usize).wrapping_sub(1)) {
            let (p, yaw, rest) = (s.p, s.yaw, s.rest);
            self.me.yaw = yaw;
            self.me.speed = 0.0;
            self.me.air = false;
            self.me.swim = false;
            self.me.p = p;
            if let Rest::Swing(i) = rest {
                // Gravity pulls it back, and the stick adds a little in the direction it is already going.
                let a = self.me.swing;
                let way = if self.spin.abs() > 0.06 { self.spin.signum() } else { inp.y.signum() };
                let push = if inp.y.abs() > 0.15 && a.abs() < 0.95 { way * inp.y.abs() * 0.52 } else { 0.0 };
                self.spin += (-9.8 / SWING_LEN * a.sin() + push - self.spin * 0.10) * dt;
                self.me.swing = (a + self.spin * dt).clamp(-1.15, 1.15);
                self.me.p = SWINGS[i] + v(0.0, -self.me.swing.cos() * SWING_LEN, -self.me.swing.sin() * SWING_LEN);
            }
        } else {
            let mut want = V3::default();
            if self.me.hug > 0.0 && self.here() {
                // Both step to the middle and face each other.
                let d = self.foe.p - self.me.p;
                if d.flat() < 2.2 && d.flat() > 1e-3 {
                    self.me.yaw += turn(self.me.yaw, heading(d)) * ease(12.0, dt);
                    let l = d.flat();
                    want = v(d.x, 0.0, d.z) * ((l - 0.62) * 3.0 / l).clamp(-3.0, 3.0);
                }
            } else if self.chase > 0.0 {
                let d = self.foe.p - self.me.p;
                want = v(d.x, 0.0, d.z).norm() * WALK;
            } else if pull > 0.08 {
                let f = dir(self.yaw);
                let r = v(-f.z, 0.0, f.x);
                want = (f * inp.y + r * inp.x) * (WALK * if self.me.swim { 0.6 } else { 1.0 });
            }
            let k = ease(if self.me.air { 4.0 } else { 13.0 }, dt);
            self.vel.x += (want.x - self.vel.x) * k;
            self.vel.z += (want.z - self.vel.z) * k;
            self.vel.y += GRAV * dt;
            let sp = self.vel.flat();
            if sp > 0.3 && self.me.hug <= 0.0 {
                self.me.yaw += turn(self.me.yaw, heading(self.vel)) * ease(11.0, dt);
            }
            let mut p = self.me.p + v(self.vel.x * dt, 0.0, self.vel.z * dt);
            self.push_out(&mut p);
            let before = p.y;
            p.y += self.vel.y * dt;
            // Mind the head.
            if self.vel.y > 0.0 && self.world.blocks.iter().any(|b| p.x > b.a.x && p.x < b.b.x && p.z > b.a.z && p.z < b.b.z && b.a.y > before + 0.8 && b.a.y < p.y + TALL) {
                p.y = before;
                self.vel.y = 0.0;
            }
            let (mut y, _) = self.floor(v(p.x, before, p.z));
            let [x0, x1, z0, z1] = POOL;
            let pool = p.x > x0 && p.x < x1 && p.z > z0 && p.z < z1;
            let water = if pool { POOL_Y } else if p.z < -9.0 || p.x.abs() > 20.0 { SEA } else { -99.0 };
            // Deep enough to float: the water holds you with your shoulders out.
            self.me.swim = y < water - 0.75 && p.y < water + 0.1;
            if self.me.swim || y < water - 0.75 {
                y = water - 0.18;
            }
            if p.y <= y || !self.me.air && self.vel.y <= 0.0 && p.y - y < STEP_UP {
                if self.me.air && self.vel.y < -4.0 {
                    self.fx |= FX_LAND;
                }
                // Steps are climbed smoothly instead of in jumps.
                p.y = if p.y < y { lerp(p.y, y, ease(18.0, dt)).max(y - STEP_UP) } else { lerp(p.y, y, ease(18.0, dt)) };
                self.vel.y = 0.0;
                self.me.air = false;
            } else {
                self.me.air = true;
            }
            if !p.x.is_finite() || p.y < -8.0 {
                p = v(1.6, DECK, 4.6);
                self.vel = V3::default();
            }
            self.me.p = p;
            self.me.speed = sp;
            self.me.step += sp * dt * 2.9;
            // One thumb is enough: walking sideways slowly brings the camera round.
            if self.chase <= 0.0 {
                self.yaw = (self.yaw + inp.x * pull * 0.85 * dt).rem_euclid(TAU);
            }
        }

        // The partner, smoothed between packets.
        self.foe_age += dt;
        self.foe.hug = (self.foe.hug - dt).max(0.0);
        self.foe.wave = (self.foe.wave - dt).max(0.0);
        let was = self.foe.p;
        self.foe.p = if (self.foe_to - self.foe.p).len() > 4.0 { self.foe_to } else { self.foe.p.lerp(self.foe_to, ease(12.0, dt)) };
        self.foe.yaw += turn(self.foe.yaw, self.foe_yaw) * ease(12.0, dt);
        self.foe.speed = lerp(self.foe.speed, (self.foe.p - was).flat() / dt, ease(9.0, dt)).min(WALK * 1.2);
        self.foe.step += self.foe.speed * dt * 2.9;

        // The camera sits behind you and comes closer when a wall is in the way.
        let (p, _, _, sit) = self.pose_of(&self.me);
        let aim = p + v(0.0, if sit { 0.95 } else { 1.25 }, 0.0);
        self.aim = if (self.aim - aim).len() > 4.0 { aim } else { self.aim.lerp(aim, ease(16.0, dt)) };
        let back = -(dir(self.yaw) * self.pitch.cos()) + v(0.0, self.pitch.sin(), 0.0);
        let full = if sit { 5.2 } else { 6.0 };
        let mut room = full;
        for i in 1..=30 {
            let d = full * i as f32 / 30.0;
            let q = self.aim + back * d;
            let hit = self.world.blocks.iter().any(|b| {
                !b.glass && b.b.x - b.a.x + b.b.z - b.a.z > 0.9 && q.x > b.a.x - 0.2 && q.x < b.b.x + 0.2 && q.y > b.a.y - 0.2 && q.y < b.b.y + 0.2 && q.z > b.a.z - 0.2 && q.z < b.b.z + 0.2
            });
            let low = if q.x > -15.0 && q.x < 12.0 && q.z > -9.0 && q.z < 6.0 { DECK } else { ground(q.x, q.z).max(SEA) } + 0.2;
            if hit || q.y < low {
                room = (d - 0.25).max(0.5);
                break;
            }
        }
        self.dist = if room < self.dist { lerp(self.dist, room, ease(22.0, dt)) } else { lerp(self.dist, room, ease(3.0, dt)) };
        self.eye = self.aim + back * self.dist;
    }
    fn draw(&self, _d: &mut Draw) {}
    fn scene(&self, _d: &mut Draw) {}
    fn camera(&self, aspect: f32) -> (V3, V3, f32) {
        (self.eye, self.aim + v(0.0, 0.25, 0.0), if aspect < 0.8 { 1.12 } else { 0.85 })
    }
    fn look(&self) -> Look {
        let s = self.sky();
        Look { top: s.zenith, low: s.horizon, fog: 0.004 }
    }
    fn pack(&self, w: &mut Wr) {
        let m = &self.me;
        w.f(m.p.x, 40.0);
        w.f(m.p.y, 40.0);
        w.f(m.p.z, 40.0);
        w.f(turn(0.0, m.yaw), 4.0);
        w.f(m.swing, 2.0);
        w.u8(m.seat);
        w.u8((m.hug / HUG * 255.0) as u8);
        w.u8(m.look.skin | (m.swim as u8) << 1 | (m.air as u8) << 2 | ((m.wave > 0.0) as u8) << 3 | self.mode << 4);
        w.u8(self.mode_seq);
        for i in m.look.wear {
            w.u8(i as u8);
        }
    }
    fn unpack(&mut self, r: &mut Rd) {
        if r.0.len() < 14 {
            return;
        }
        let fresh = !self.here();
        self.foe_to = v(r.f(40.0), r.f(40.0), r.f(40.0));
        self.foe_yaw = r.f(4.0);
        let swing = r.f(2.0);
        let seat = r.u8();
        let hug = r.u8() as f32 / 255.0 * HUG;
        let bits = r.u8();
        let seq = r.u8();
        self.foe.swing = if self.foe.seat == seat { lerp(self.foe.swing, swing, 0.6) } else { swing };
        self.foe.seat = if seat as usize <= self.world.seats.len() { seat } else { 0 };
        // A hug that has just begun on the other phone begins here too, if we are close.
        if hug > HUG - 1.0 && self.foe.hug <= 0.0 && self.me.hug <= 0.0 && (self.foe_to - self.me.p).len() < 2.6 {
            if self.me.seat > 0 {
                self.stand();
            }
            self.me.hug = hug;
            self.fx |= FX_GOOD | FX_HIT;
        }
        self.foe.hug = hug;
        let mut wear = [-1; 4];
        if r.0.len() >= 4 {
            for i in &mut wear {
                *i = r.u8() as i8;
            }
        }
        self.foe.look = Pet { skin: bits & 1, wear, ..Pet::default() };
        self.foe.swim = bits & 2 != 0;
        self.foe.air = bits & 4 != 0;
        if bits & 8 != 0 && self.foe.wave <= 0.3 {
            self.foe.wave = 0.6;
        }
        let ahead = seq.wrapping_sub(self.mode_seq);
        // If both changed the sky at the same moment, the later one in the list wins on both phones.
        if (1..128).contains(&ahead) || ahead == 0 && bits >> 4 & 3 > self.mode {
            self.mode = bits >> 4 & 3;
            self.mode_seq = seq;
        }
        if fresh {
            self.foe.p = self.foe_to;
            self.foe.yaw = self.foe_yaw;
            // Two people who meet do not stand inside each other.
            if (self.foe_to - self.me.p).flat() < 0.5 && self.me.seat == 0 {
                self.me.p.x += 1.1;
            }
            self.fx |= FX_GOOD;
        }
        self.foe_age = 0.0;
    }
    fn outcome(&self) -> Option<Outcome> {
        None
    }
    /// Where the partner's name goes (-1..1, or 9 when out of sight), what the button does, and bits: 1 partner here, 2 close enough to hug.
    fn hud(&self) -> Hud {
        let s = if self.here() { self.screen(self.pose_of(&self.foe).0 + v(0.0, if self.foe.look.skin == 0 { 2.0 } else { 1.75 }, 0.0)) } else { None };
        let d = (self.foe.p - self.me.p).len();
        let bits = self.here() as u8 | ((self.here() && d < 7.0) as u8) << 1;
        Hud { mine: s.map_or(9.0, |q| q.0), theirs: s.map_or(9.0, |q| q.1), a: self.action() as f32, b: bits as f32, c: self.mode as f32 }
    }
    fn fx(&mut self) -> u8 {
        core::mem::take(&mut self.fx)
    }
    fn think(&self, _level: f32) -> Input {
        Input::default()
    }
    fn home(&mut self) -> Option<&mut Home> {
        Some(self)
    }
    fn place(&self) -> Option<&Home> {
        Some(self)
    }
    fn seen(&self, m: &[f32; 16]) {
        self.view.set(*m);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn run(h: &mut Home, secs: f32, inp: Input) {
        for _ in 0..(secs * 60.0) as usize {
            h.step(STEP, inp);
            assert!(h.me.p.x.is_finite() && h.me.p.y > -3.0 && h.me.p.y < 12.0);
        }
    }
    fn tell(a: &Home, b: &mut Home) {
        let mut q = Vec::new();
        a.pack(&mut Wr(&mut q));
        assert!(q.len() <= 30);
        b.unpack(&mut Rd(&q));
    }
    /// Walks straight towards a place, like a thumb on the stick would.
    fn go(h: &mut Home, x: f32, z: f32) {
        for _ in 0..60 * 12 {
            let d = v(x - h.me.p.x, 0.0, z - h.me.p.z);
            if d.flat() < 0.25 {
                return;
            }
            h.yaw = heading(d);
            h.step(STEP, Input { x: 0.0, y: (d.flat() * 1.5).min(1.0), buttons: 0 });
        }
        panic!("stuck at {:?} on the way to {x}, {z}", h.me.p);
    }

    #[test]
    fn the_house_can_be_walked() {
        let mut h = Home::new(Pet::default());
        run(&mut h, 0.5, Input::default());
        assert!((h.me.p.y - DECK).abs() < 0.05, "starts on the deck, not at {}", h.me.p.y);
        // In through the open door, to the stairs, up, and out onto the balcony.
        for (x, z) in [(-1.5, 2.9), (-3.0, -1.9), (-5.5, -1.9), (-5.9, -6.6), (-6.5, -7.1), (-12.9, -7.2)] {
            go(&mut h, x, z);
        }
        assert!((h.me.p.y - UPPER).abs() < 0.1, "upstairs is {}", h.me.p.y);
        for (x, z) in [(-12.9, -5.2), (-8.0, -5.0), (-6.0, -2.3), (-3.0, -2.3), (2.3, 1.0)] {
            go(&mut h, x, z);
        }
        assert!((h.me.p.y - UPPER).abs() < 0.1);
        // The rail holds.
        h.yaw = PI / 2.0;
        run(&mut h, 2.0, Input { x: 0.0, y: 1.0, buttons: 0 });
        assert!(h.me.p.x < 2.9 && (h.me.p.y - UPPER).abs() < 0.1);
    }
    #[test]
    fn every_seat_works_and_lets_go() {
        let n = Home::new(Pet::default()).world.seats.len();
        for i in 0..n {
            let mut h = Home::new(Pet::default());
            h.me.seat = i as u8 + 1;
            run(&mut h, 0.5, Input::default());
            h.step(STEP, Input { x: 0.0, y: 0.0, buttons: BTN_A });
            assert_eq!(h.me.seat, 0);
            run(&mut h, 1.0, Input::default());
            let a = h.me.p;
            h.yaw = 0.3;
            for k in 0..8 {
                h.yaw = k as f32 * 0.78;
                run(&mut h, 0.4, Input { x: 0.0, y: 1.0, buttons: 0 });
            }
            assert!((h.me.p - a).len() > 0.2, "seat {i} leaves you stuck at {a:?}");
        }
    }
    #[test]
    fn swings_build_up_slowly_and_stop_at_a_limit() {
        let mut h = Home::new(Pet::default());
        h.me.seat = h.world.seats.iter().position(|s| s.rest == Rest::Swing(0)).unwrap() as u8 + 1;
        let (mut early, mut late) = (0.0f32, 0.0f32);
        for i in 0..60 * 60 {
            h.step(STEP, Input { x: 0.0, y: 1.0, buttons: 0 });
            let a = h.me.swing.abs();
            if i < 180 {
                early = early.max(a);
            } else {
                late = late.max(a);
            }
        }
        println!("swing {early} then {late}");
        assert!(early < 0.6 && late > 0.7 && late < 1.16);
        run(&mut h, 60.0, Input::default());
        assert!(h.me.swing.abs() < 0.2);
    }
    #[test]
    fn a_hug_reaches_both() {
        let (mut a, mut b) = (Home::new(Pet::default()), Home::new(Pet { skin: 1, wear: [9, 15, 7, 31], ..Pet::default() }));
        b.me.p.x += 3.0;
        for i in 0..60 * 6 {
            if i == 60 {
                assert_eq!(a.ask(3, 0.0, 0.0), 1);
            }
            a.step(STEP, Input::default());
            b.step(STEP, Input::default());
            if i % 4 == 0 {
                tell(&a, &mut b);
                tell(&b, &mut a);
            }
            if i == 60 * 4 {
                assert!(a.hearts() && b.hearts());
                let d = (a.me.p - b.me.p).flat();
                assert!(d > 0.4 && d < 0.95, "{d}");
            }
        }
        b.ask(4, 0.0, 0.0);
        tell(&b, &mut a);
        assert_eq!(a.mode, 1);
        for _ in 0..60 * 6 {
            a.step(STEP, Input::default());
        }
        assert!(!a.here());
    }
    #[test]
    fn junk_and_size() {
        let mut h = Home::new(Pet::default());
        let mut r = Rng::new(3);
        let t = std::time::Instant::now();
        for _ in 0..2000 {
            let b: Vec<u8> = (0..r.next() % 30).map(|_| r.next() as u8).collect();
            h.unpack(&mut Rd(&b));
            h.step(STEP, Input { x: r.range(-1.0, 1.0), y: r.range(-1.0, 1.0), buttons: r.next() as u8 });
            h.ask((r.next() % 9) as i32, r.range(-2.0, 2.0), f32::NAN);
        }
        println!("{:?} a step", t.elapsed() / 2000);
        let (mut a, mut b) = (Mesh::new(), Mesh::new());
        let t = std::time::Instant::now();
        for _ in 0..100 {
            a.v.clear();
            b.v.clear();
            h.bodies(&mut a);
            h.air(&mut b, v(1.0, 0.0, 0.0), v(0.0, 1.0, 0.0));
        }
        let w = &h.world;
        println!("{} solid, {} glass, {} water, {} moving, {} air triangles, {:?} a frame", w.solid.v.len() / 3, w.glass.v.len() / 3, w.water.v.len() / 3, a.v.len() / 3, b.v.len() / 3, t.elapsed() / 100);
        assert!(w.solid.v.len() / 3 < 90_000);
    }
}
