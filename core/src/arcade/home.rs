//! Hangout: no winning and no losing, just a place to be together. Walk, sit, swing, swim and hug.
//!
//! Each phone moves its own character. The time of day and the weather come from the clock, so both phones see the
//! same sky without sending anything.
use super::city::PARKED;
use super::draw::{mix, rgb, Col, Draw};
use super::drive::{self, Cab, Ride};
use super::math::*;
use super::mesh::{Mesh, Tf};
use super::pet::{self, Look as Pet, Pose};
use super::roof::{BOARD, COURT, FAR, FIRE, HOOP, MACHINES, RING, ROCKETS};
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
    /// 0 = not in a vehicle, 1 the car, 2 the motorbike. Role 0 drives, 1 rides along.
    ride: u8,
    role: u8,
    swing: f32,
    hug: f32,
    wave: f32,
    /// Arms up with the ball.
    aim: f32,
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

const BALL: f32 = 0.2;
/// The best moment to let go of the ball, on a bar from 0 to 1.
const SWEET: f32 = 0.72;
/// First to this many points wins.
const GOAL: u8 = 21;

/// Things that make a sound. `Sounds.kt` has the same list.
pub mod snd {
    pub const WOOD: u32 = 1;
    pub const STONE: u32 = 1 << 1;
    pub const GRASS: u32 = 1 << 2;
    pub const JUMP: u32 = 1 << 3;
    pub const SIT: u32 = 1 << 4;
    pub const SPLASH: u32 = 1 << 5;
    pub const BOUNCE: u32 = 1 << 6;
    pub const RIM: u32 = 1 << 7;
    pub const THROW: u32 = 1 << 8;
    pub const SCORE: u32 = 1 << 9;
    pub const HUG: u32 = 1 << 10;
    pub const ROCKET: u32 = 1 << 11;
    pub const BURST: u32 = 1 << 12;
    pub const MEET: u32 = 1 << 13;
    pub const WIN: u32 = 1 << 14;
    pub const LOSE: u32 = 1 << 15;
    pub const BUNNY: u32 = 1 << 16;
    pub const KITTEN: u32 = 1 << 17;
    pub const DOOR: u32 = 1 << 18;
    pub const CRASH: u32 = 1 << 19;
    pub const HORN: u32 = 1 << 20;
}
/// Seconds from a rocket's start to its burst.
const RISE: f32 = 1.25;
/// How close and how far the camera may go.
const ZOOM: [f32; 2] = [0.42, 1.7];

#[derive(Clone, Copy, Default)]
struct Ball {
    p: V3,
    v: V3,
    /// Seconds since it was thrown, 0 while it is in the hands.
    t: f32,
    /// What it is worth, until it has gone through.
    worth: u8,
}
#[derive(Clone, Copy)]
struct Rocket {
    seed: u32,
    t: f32,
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
    /// Two fingers bring the camera closer or further away: 1 is the usual distance.
    zoom: f32,
    pinch: f32,
    /// What could be heard since the screen last asked, one bit each, see [snd].
    snd: u32,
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
    foe_place: u8,
    /// The partner's app is from before the rooftop.
    foe_old: bool,
    /// The arcade game I would like to play, plus one, and for how long I keep asking.
    want: u8,
    want_t: f32,
    foe_want: u8,
    charge: Option<f32>,
    ball: Ball,
    /// Where the partner's ball is drawn, where it is going (none = their hands), and whether it is held up.
    foe_ball: Option<V3>,
    foe_ball_to: Option<V3>,
    foe_aim: bool,
    score: u8,
    foe_score: u8,
    /// Who won, and how much longer we celebrate.
    won: (u8, f32),
    rockets: Vec<Rocket>,
    fired: u8,
    foe_fired: Option<u8>,
    pause: f32,
    rides: [Ride; 2],
    /// I was the last to drive it, so my phone says where it is.
    mine: [bool; 2],
    /// Where my partner's phone says a vehicle is now.
    told: [Option<Ride>; 2],
    /// Settles who drives when both got in at the same moment.
    coin: u8,
    cabs: Vec<Cab>,
    inside: bool,
    /// Where I look from the seat, and how long until the view straightens itself.
    gaze: (f32, f32),
    look: f32,
    cuddle: bool,
    cuddle_seq: u8,
    honk: f32,
    foe_honk: bool,
    /// Black marks on the road: two ends, half as wide, and how old.
    marks: Vec<(V3, V3, V3, f32)>,
    ended: [V3; 4],
    view: Cell<[f32; 16]>,
}

fn parked() -> [Ride; 2] {
    PARKED.map(|p| Ride { p, ..Ride::default() })
}
fn now() -> f64 {
    std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map_or(0.0, |d| d.as_secs_f64())
}
/// 0..0.72 is day (sunrise to sunset), the rest is night.
fn hour(mode: u8, clock: f64, place: u8) -> f32 {
    match mode {
        // Over the city it is always evening: mostly night, with a sunset now and then.
        0 if place >= 1 => {
            let k = 0.5 - 0.5 * (clock / DAY * std::f64::consts::TAU).cos() as f32;
            0.645 + 0.215 * (k * 2.4).min(1.0)
        }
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

/// The strength bar runs up and down for as long as the button is held.
fn bar(t: f32) -> f32 {
    let k = (t * 0.95) % 2.0;
    if k > 1.0 { 2.0 - k } else { k }
}

/// How far from the middle a place reaches, for the packets.
fn reach(place: u8) -> f32 {
    if place == 2 { 400.0 } else { 40.0 }
}
fn turn_of(a: f32) -> f32 {
    turn(0.0, a)
}

impl Home {
    /// What my partner's phone says about the vehicles.
    fn hear_ride(&mut self, r: &mut Rd) {
        let b = r.u8();
        let was = (self.foe.ride, self.foe.role);
        (self.foe.ride, self.foe.role) = (if b & 3 > 2 { 0 } else { b & 3 }, b >> 2 & 1);
        if was.0 != self.foe.ride && (self.rides[was.0.max(self.foe.ride) as usize - 1].p - self.me.p).len() < 25.0 {
            self.snd |= snd::DOOR;
        }
        let honk = b >> 7 != 0;
        if honk && !self.foe_honk {
            self.snd |= snd::HORN;
        }
        self.foe_honk = honk;
        let seq = b >> 4 & 7;
        let ahead = seq.wrapping_sub(self.cuddle_seq) & 7;
        if (1..4).contains(&ahead) {
            let on = b >> 3 & 1 != 0;
            if on && !self.cuddle {
                self.snd |= snd::HUG;
                self.fx |= FX_GOOD;
            }
            (self.cuddle, self.cuddle_seq) = (on, seq);
        }
        let h = r.u8();
        if h & 3 == 0 || h & 3 > 2 || r.0.len() < 14 {
            return;
        }
        let i = (h & 3) as usize - 1;
        let (seq, coin) = (r.u8(), r.u8());
        let n = |x: u8, k: f32| x as i8 as f32 / 100.0 * k;
        let t = Ride {
            p: v(r.f(400.0), DECK, r.f(400.0)), yaw: r.f(4.0), v: v(r.f(60.0), 0.0, r.f(60.0)), steer: n(r.u8(), 0.7), r: n(r.u8(), 3.3), seq,
            brake: h & 4 != 0, hand: h & 8 != 0, gas: (h >> 4 & 3) as f32 / 3.0, slip: (h >> 6) as f32 / 3.0, ..Ride::default()
        };
        let (me, foe) = (i as u8 + 1, self.foe.ride == i as u8 + 1 && self.foe.role == 0);
        let driving = self.me.ride == me && self.me.role == 0;
        if self.mine[i] {
            let ahead = seq.wrapping_sub(self.rides[i].seq);
            let newer = (1..128).contains(&ahead) || ahead == 0 && coin > self.coin;
            if if foe == driving { !newer } else { driving } {
                return;
            }
            self.mine[i] = false;
            if driving {
                // We both wanted to drive, and they were first. I sit next to them.
                self.me.role = 1;
            }
        }
        if self.told[i].is_none() && (self.rides[i].p - t.p).len() > 3.0 {
            self.rides[i] = t;
        }
        self.rides[i].seq = seq;
        self.told[i] = Some(t);
        // Both cannot sit in the same seat.
        if self.me.ride == me && self.me.role == 1 && self.foe.ride == me && self.foe.role == 1 && coin > self.coin {
            self.me.role = 0;
            (self.mine[i], self.told[i]) = (true, None);
        }
    }
    /// Headlights on the road, tyre marks and a little smoke.
    fn road(&self, m: &mut Mesh, right: V3, up: V3) {
        for (a, b, w, t) in &self.marks {
            let k = (1.0 - t / 9.0) * 0.5;
            m.flat([*a - *w, *a + *w, *b + *w], rgb(0x0B0A0D), [k; 3]);
            m.flat([*a - *w, *b + *w, *b - *w], rgb(0x0B0A0D), [k; 3]);
        }
        let dark = self.sky().night;
        for (i, r) in self.rides.iter().enumerate() {
            let n = i as u8 + 1;
            if dark > 0.3 && (self.me.ride == n || self.here() && self.foe.ride == n) {
                drive::beam(m, r.p, r.yaw, 0.34 * dark);
            }
            if r.slip > 0.3 {
                let back = r.p - dir(r.yaw) * 1.5;
                for k in 0..8 {
                    let f = k as f32;
                    let t = (self.t * 1.9 + f * 0.37).fract();
                    let side = dir(r.yaw + PI / 2.0) * ((k % 2) as f32 * 1.8 - 0.9) * if i == 1 { 0.1 } else { 1.0 };
                    let c = back + side - r.v * (t * 0.05) + v((f * 3.1).sin() * 0.3, 0.2 + t * 0.8, (f * 5.3).cos() * 0.3);
                    let s = 0.22 + t * 0.6;
                    let a = (1.0 - t) * 0.20 * r.slip;
                    for j in 0..6 {
                        let p = |j: i32| {
                            let (y, x) = (j as f32 * PI / 3.0).sin_cos();
                            c + right * (x * s) + up * (y * s)
                        };
                        m.flat([c, p(j), p(j + 1)], rgb(0xD9D3DA), [a, 0.0, 0.0]);
                    }
                }
            }
        }
        for c in &self.cabs {
            if dark > 0.3 && (c.p - self.eye).len() < 70.0 {
                drive::beam(m, c.p, c.yaw, 0.22 * dark);
            }
        }
    }
    #[cfg(test)]
    fn new(look: Pet) -> Home {
        Home::at(look, 0)
    }
    pub fn at(look: Pet, place: u8) -> Home {
        let clock = now();
        let (wind, rain) = weather(clock);
        let world = World::build(place);
        let p = world.start;
        let mut h = Home {
            world, me: Body { p, yaw: 0.0, look, ..Default::default() }, foe: Body::default(), foe_to: p, foe_yaw: 0.0, foe_age: 99.0,
            vel: V3::default(), spin: 0.0, yaw: -0.12, pitch: 0.16, dist: 6.0, zoom: 1.0, pinch: 0.0, snd: 0, eye: p + v(0.0, 2.5, 6.0), aim: p, t: 0.0, held: 0, fx: 0, clock, mode: 0, mode_seq: 0,
            hour: hour(0, clock, place), wind, rain, chase: 0.0, fixed: None,
            foe_place: place, foe_old: false, want: 0, want_t: 0.0, foe_want: 0, charge: None, ball: Ball::default(), foe_ball: None, foe_ball_to: None, foe_aim: false, score: 0, foe_score: 0, won: (0, 0.0),
            rockets: Vec::new(), fired: 0, foe_fired: None, pause: 0.0,
            rides: parked(), mine: [false; 2], told: [None; 2], coin: (clock * 1e4) as u64 as u8, cabs: Vec::new(), inside: false, gaze: (0.0, 0.0), look: 0.0, cuddle: false, cuddle_seq: 0, honk: 0.0, foe_honk: false,
            marks: Vec::new(), ended: [V3::default(); 4], view: Cell::new([0.0; 16]),
        };
        h.traffic();
        h
    }
    fn traffic(&mut self) {
        self.cabs = if self.world.place == 2 { drive::cabs(&self.world) } else { Vec::new() };
        for c in &mut self.cabs {
            c.step(&self.world, self.clock, 0.0, &[]);
        }
    }
    pub fn here(&self) -> bool {
        self.foe_age < GONE && self.foe_place == self.world.place
    }
    /// Goes to the other place. Everything about the partner stays, they may follow.
    fn go(&mut self, place: u8) {
        if place == self.world.place || place > 2 {
            return;
        }
        self.world = World::build(place);
        let p = self.world.start;
        self.me = Body { p, look: self.me.look, ..Default::default() };
        (self.vel, self.spin, self.chase, self.charge, self.want) = (V3::default(), 0.0, 0.0, None, 0);
        (self.yaw, self.pitch, self.dist, self.aim, self.eye) = (-0.12, 0.16, 6.0, p, p + v(0.0, 2.5, 6.0));
        (self.ball, self.foe_ball, self.score, self.won) = (Ball::default(), None, 0, (0, 0.0));
        self.rockets.clear();
        self.marks.clear();
        (self.rides, self.mine, self.told, self.cuddle, self.gaze) = (parked(), [false; 2], [None; 2], false, (0.0, 0.0));
        (self.foe.ride, self.foe.role) = (0, 0);
        self.traffic();
        self.hour = hour(self.mode, self.clock, place);
    }
    /// The height of open ground, where there is no floor.
    fn land(&self, x: f32, z: f32) -> f32 {
        if self.world.place >= 1 { DECK } else { ground(x, z) }
    }
    /// The app's own messages: 1 turn the camera, 2 tap at a place on the screen (-1..1), 3 hug, 4 next sky, 5 wave, 6 sky to `a`, 7 and 8 stand at a, b downstairs or upstairs, 9 keep wind a and rain b (7 to 9 are for tests), 10 go to place a, 11 ask to play game a.
    pub fn ask(&mut self, op: i32, a: f32, b: f32) -> i32 {
        if !a.is_finite() || !b.is_finite() {
            return 0;
        }
        match op {
            1 if self.me.ride > 0 && self.inside => {
                self.gaze = ((self.gaze.0 + a).clamp(-2.6, 2.6), (self.gaze.1 - b).clamp(-0.7, 0.6));
                self.look = 1.2;
            }
            1 => {
                self.look = 1.6;
                self.yaw = (self.yaw + a).rem_euclid(TAU);
                self.pitch = (self.pitch + b).clamp(-0.35, 1.15);
            }
            2 => {
                let Some((x, y, w)) = self.screen(self.foe.p + v(0.0, 0.8, 0.0)) else { return 0 };
                let r = (2.2 / w).clamp(0.12, 0.6);
                return (self.here() && (a - x).abs() < r * 1.3 && (b - y).abs() < r) as i32;
            }
            3 if self.beside_me() => {
                self.cuddle = !self.cuddle;
                self.cuddle_seq = (self.cuddle_seq + 1) & 7;
                if self.cuddle {
                    self.snd |= snd::HUG;
                    self.fx |= FX_GOOD;
                }
                return 1;
            }
            3 if self.me.ride > 0 => return 0,
            3 if self.here() && self.foe.ride == 0 => {
                self.chase = 2.6;
                return 1;
            }
            4 => {
                self.mode = (self.mode + 1) % 4;
                self.mode_seq = self.mode_seq.wrapping_add(1);
            }
            5 => {
                self.me.wave = 2.0;
                self.voice(self.me.look.skin);
            }
            6 => {
                self.mode = (a as i32).clamp(0, 3) as u8;
                self.hour = hour(self.mode, self.clock, self.world.place);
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
            10 => self.go(a.clamp(0.0, 2.0) as u8),
            // Play game number a together, or stop asking with -1.
            11 => {
                self.want = (a as i32 + 1).clamp(0, 5) as u8;
                self.want_t = 25.0;
            }
            // For tests: a rocket, and a throw of strength a.
            12 => self.fire(),
            13 => self.throw(a.clamp(0.0, 1.0)),
            // Two fingers: a is how much wider they are than a moment ago.
            14 => {
                self.zoom = (self.zoom / a.clamp(0.5, 2.0)).clamp(ZOOM[0], ZOOM[1]);
                self.pinch = 0.4;
                return (self.zoom * 100.0) as i32;
            }
            // What could be heard since the last time.
            15 => return core::mem::take(&mut self.snd) as i32,
            // What the place itself sounds like: rain, night and the fire, 0 to 15 each, then the place.
            16 => {
                let n = |f: f32| (f.clamp(0.0, 1.0) * 15.0) as i32;
                let fire = if self.world.place == 1 { 1.0 - (self.me.p - FIRE).len() / 8.0 } else { 0.0 };
                return n(self.rain) | n(self.sky().night) << 4 | n(fire) << 8 | (self.world.place as i32) << 12;
            }
            // In the city: get out, look from the seat or from behind, the horn, and bring the car to me.
            17 if self.me.ride > 0 => self.get_out(),
            18 => {
                self.inside = !self.inside;
                self.gaze = (0.0, 0.0);
                return self.inside as i32;
            }
            19 if self.me.ride > 0 && self.honk <= 0.0 => {
                self.honk = 0.5;
                self.snd |= snd::HORN;
            }
            20 if self.lost() => self.call(),
            // The nearest engine: how fast it turns (0 to 63), how much its tyres slide (0 to 15), and which one it is.
            21 => {
                let mut best = (0.0, 0);
                for i in 0..2u8 {
                    let on = self.me.ride == i + 1 || self.here() && self.foe.ride == i + 1;
                    let near = if self.me.ride == i + 1 { 1.0 } else { 1.0 - (self.rides[i as usize].p - self.me.p).len() / 40.0 };
                    if on && near > best.0 {
                        best = (near, i + 1);
                    }
                }
                let Some(r) = self.rides.get((best.1 as usize).wrapping_sub(1)) else { return 0 };
                let (v, gear) = (r.speed(), 9.5);
                // Four gears, heard as the note climbing and falling back.
                let k = ((v / gear).fract() * 0.55 + (v / 42.0).min(1.0) * 0.45) * (v / 3.0).min(1.0);
                let n = |f: f32, m: f32| (f.clamp(0.0, 1.0) * m) as i32;
                return n(k * 0.75 + r.gas * 0.25, 63.0) | n(r.slip, 15.0) << 6 | (best.1 as i32) << 10 | n(best.0, 15.0) << 12;
            }
            // For tests: stand the car at a, b, along the highway if that is where it is.
            22 if self.world.place == 2 => {
                let p = v(a, DECK, b);
                let (s, out, _) = self.world.beside(p);
                let yaw = if out.abs() < 14.0 { heading(self.world.along(s + 2.0).1) } else { self.rides[0].yaw };
                self.rides[0] = Ride { p, yaw, seq: self.rides[0].seq, ..Ride::default() };
                self.mine[0] = true;
                self.board(0, 0);
            }
            _ => {}
        }
        self.mode as i32
    }
    fn voice(&mut self, skin: u8) {
        self.snd |= if skin == 0 { snd::BUNNY } else { snd::KITTEN };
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
        let house = self.world.place >= 1 || p.x > -15.0 && p.x < 12.0 && p.z > -9.0 && p.z < 6.0;
        let mut y = if self.world.place >= 1 { DECK } else if house { -1.15 } else { ground(p.x, p.z) };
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
        let [x0, x1, z0, z1] = self.world.edge;
        p.x = p.x.clamp(x0, x1);
        p.z = p.z.clamp(z0, z1);
        if self.world.place == 2 {
            let (_, out, n) = self.world.beside(*p);
            let most = drive::rail(*p) - 0.5;
            if out > most {
                *p = *p - n * (out - most);
            }
            for (i, r) in self.rides.iter().enumerate() {
                let (c, size) = r.round(i == 1);
                for q in c {
                    let d = v(p.x - q.x, 0.0, p.z - q.z);
                    let l = d.flat();
                    if l < size + 0.15 && l > 1e-3 {
                        *p = *p + d * ((size + 0.15 - l) / l);
                    }
                }
            }
        }
    }
    /// My partner sits in the same car, or on the same motorbike.
    fn beside_me(&self) -> bool {
        self.me.ride > 0 && self.here() && self.foe.ride == self.me.ride
    }
    fn cuddling(&self) -> bool {
        self.cuddle && self.beside_me()
    }
    /// The vehicle within reach: its number, and whether my partner drives it.
    fn at_hand(&self) -> Option<(usize, bool)> {
        if self.world.place != 2 {
            return None;
        }
        let mut best = (2.5f32, None);
        for (i, r) in self.rides.iter().enumerate() {
            let l = (r.p - self.me.p).flat();
            let driven = self.here() && self.foe.ride == i as u8 + 1 && self.foe.role == 0;
            if l < best.0 && r.speed() < 4.0 {
                best = (l, Some((i, driven)));
            }
        }
        best.1
    }
    fn lost(&self) -> bool {
        self.world.place == 2 && self.me.ride == 0 && self.me.seat == 0 && !(self.here() && self.foe.ride == 1) && self.rides.iter().all(|r| (r.p - self.me.p).flat() > 24.0)
    }
    /// The car comes to me, onto the nearest free spot in front.
    fn call(&mut self) {
        let mut r = Ride { p: self.me.p + dir(self.yaw) * 4.0, yaw: self.yaw + PI / 2.0, seq: self.rides[0].seq.wrapping_add(1), ..Ride::default() };
        r.p.y = DECK;
        for _ in 0..12 {
            r.collide(&self.world, &[(self.me.p, 1.2, V3::default())], false);
            (r.v, r.r) = (V3::default(), 0.0);
        }
        self.rides[0] = r;
        (self.mine[0], self.told[0]) = (true, None);
        self.snd |= snd::HORN;
    }
    fn board(&mut self, i: usize, role: u8) {
        (self.me.ride, self.me.role, self.me.hug, self.me.air, self.me.speed, self.chase) = (i as u8 + 1, role, 0.0, false, 0.0, 0.0);
        self.cuddle = false;
        self.gaze = (0.0, 0.0);
        self.vel = V3::default();
        if role == 0 {
            (self.mine[i], self.told[i]) = (true, None);
            self.rides[i].seq = self.rides[i].seq.wrapping_add(1);
        }
        self.look = 0.0;
        self.snd |= snd::DOOR;
        self.fx |= FX_LAND | FX_TAP;
    }
    fn get_out(&mut self) {
        let i = self.me.ride as usize - 1;
        let (r, side) = (self.rides[i], if self.me.role == 0 { -1.0 } else { 1.0 });
        let right = dir(r.yaw + PI / 2.0);
        (self.me.ride, self.cuddle) = (0, false);
        // The side you sat on, unless there is a wall.
        let mut best = (f32::MAX, r.p);
        for (k, d) in [(0.0, right * (1.75 * side)), (0.3, right * (-1.75 * side)), (0.6, dir(r.yaw) * -3.1), (0.6, dir(r.yaw) * 3.1)] {
            let want = r.p + d;
            let mut p = want;
            self.push_out(&mut p);
            let off = (p - want).len() + k;
            if off < best.0 {
                best = (off, p);
            }
        }
        self.me.p = v(best.1.x, DECK, best.1.z);
        self.me.yaw = r.yaw;
        self.yaw = r.yaw.rem_euclid(TAU);
        self.vel = V3::default();
        self.snd |= snd::DOOR;
        self.fx |= FX_TAP;
    }
    /// Everything on wheels, once a step.
    fn roll(&mut self, dt: f32, x: f32, buttons: u8) {
        self.honk -= dt;
        self.look -= dt;
        let here = self.here();
        for i in 0..2 {
            let bike = i == 1;
            let (mine, driving) = (self.mine[i], self.me.ride == i as u8 + 1 && self.me.role == 0);
            if mine {
                let mut r = self.rides[i];
                if driving || r.speed() > 0.05 {
                    let soft = !self.world.paved(r.p);
                    let (x, b) = if driving { (x, buttons) } else { (0.0, drive::HAND) };
                    r.step(dt, x, b, bike, soft);
                    let mut round: Vec<(V3, f32, V3)> = self.cabs.iter().filter(|c| (c.p - r.p).flat() < 9.0).flat_map(|c| c.round()).collect();
                    let (c, size) = self.rides[1 - i].round(!bike);
                    round.extend(c.map(|c| (c, size, self.rides[1 - i].v)));
                    let hard = r.collide(&self.world, &round, bike);
                    if hard > 2.0 {
                        self.snd |= snd::CRASH;
                        self.fx |= FX_HIT;
                        for c in self.cabs.iter_mut().filter(|c| (c.p - r.p).flat() < 5.5) {
                            c.halt();
                        }
                    }
                    if !driving && r.speed() < 0.3 {
                        (r.v, r.r) = (V3::default(), 0.0);
                    }
                }
                r.p.y = DECK;
                if !r.p.x.is_finite() || !r.yaw.is_finite() || !r.v.x.is_finite() {
                    r = Ride { seq: r.seq, ..parked()[i] };
                }
                self.rides[i] = r;
            } else if let Some(t) = &mut self.told[i] {
                // The last word from the other phone, carried on at the same speed until the next one.
                if !here {
                    (t.v, t.r, t.gas) = (V3::default(), 0.0, 0.0);
                }
                t.p = t.p + t.v * dt;
                t.yaw += t.r * dt;
                let r = &mut self.rides[i];
                let was = r.forward();
                let d = t.p - r.p;
                r.p = if d.len() > 12.0 { t.p } else { r.p + t.v * dt + (d - t.v * dt) * ease(9.0, dt) };
                r.yaw += t.r * dt + turn(r.yaw + t.r * dt, t.yaw) * ease(9.0, dt);
                r.v = r.v.lerp(t.v, ease(14.0, dt));
                let k = ease(12.0, dt);
                (r.r, r.steer, r.gas, r.slip) = (lerp(r.r, t.r, k), lerp(r.steer, t.steer, k), lerp(r.gas, t.gas, k), lerp(r.slip, t.slip, k));
                (r.brake, r.hand) = (t.brake, t.hand);
                let push = (r.forward() - was) / dt;
                r.dress(dt, push, bike);
            }
            // Tyre marks.
            let r = self.rides[i];
            let right = dir(r.yaw + PI / 2.0);
            for (k, s) in [-1.0f32, 1.0].into_iter().enumerate() {
                let p = r.p - dir(r.yaw) * if bike { 0.8 } else { 1.32 } + right * (s * if bike { 0.03 } else { 0.9 }) + v(0.0, 0.045, 0.0);
                let e = &mut self.ended[i * 2 + k];
                let d = (p - *e).len();
                if r.slip < 0.3 || d > 3.0 {
                    *e = p;
                } else if d > 0.45 {
                    self.marks.push((*e, p, right * 0.11, 0.0));
                    *e = p;
                }
            }
        }
        for m in &mut self.marks {
            m.3 += dt;
        }
        self.marks.retain(|m| m.3 < 9.0);
        let n = self.marks.len();
        if n > 240 {
            self.marks.drain(..n - 240);
        }
        let mut way: Vec<(V3, f32, V3)> = Vec::with_capacity(6);
        for (i, r) in self.rides.iter().enumerate() {
            let (c, size) = r.round(i == 1);
            way.extend(c.map(|c| (c, size, r.v)));
        }
        if self.me.ride == 0 {
            way.push((self.me.p, 0.5, V3::default()));
        }
        if here && self.foe.ride == 0 {
            way.push((self.foe.p, 0.5, V3::default()));
        }
        for c in &mut self.cabs {
            c.step(&self.world, self.clock, dt, &way);
        }
    }
    /// Where a pet sits in its vehicle. Cuddling moves both towards the middle.
    fn saddle(&self, b: &Body) -> Option<Tf> {
        let i = (b.ride as usize).wrapping_sub(1);
        let r = self.rides.get(i)?;
        let t = drive::seat(r, i == 1, b.role);
        if i == 1 || b.hug <= 0.0 || !self.cuddling() {
            return Some(t);
        }
        let k = (b.hug / (HUG * 0.5)).min(1.0);
        Some(t.then(&if b.role == 0 { Tf::new(v(0.10 * k, 0.0, 0.0), 0.10 * k, 0.0, -0.13 * k) } else { Tf::new(v(-0.26 * k, 0.0, 0.0), -0.30 * k, 0.0, 0.26 * k) }))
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
    /// 0 jump, 1 sit, 2 swing, 3 stand up, 4 throw the ball, 5 fireworks, 6.. play an arcade game, 11 drive, 12 ride along, 13 get out
    fn action(&self) -> u8 {
        if self.me.ride > 0 {
            let driver = self.me.role == 0 || self.beside_me() && self.foe.role == 0;
            return if driver { 13 } else { 11 };
        }
        if let (Some((_, driven)), 0) = (self.at_hand(), self.me.seat) {
            return if driven { 12 } else { 11 };
        }
        if self.me.seat > 0 {
            return 3;
        }
        match self.free_seat() {
            Some(i) if self.world.seats[i].rest == Rest::Chair => 1,
            Some(_) => 2,
            None if self.world.place == 1 => {
                let near = |p: V3, r: f32| (p - self.me.p).flat() < r;
                if let Some(i) = MACHINES.iter().position(|m| near(*m - v(0.0, 0.0, 0.9), 0.82)) {
                    6 + i as u8
                } else if near(ROCKETS, 1.7) {
                    5
                } else if self.on_court() {
                    4
                } else {
                    0
                }
            }
            None => 0,
        }
    }
    fn on_court(&self) -> bool {
        let ([x0, x1, z0, z1], p) = (COURT, self.me.p);
        self.world.place == 1 && p.x > x0 && p.x < x1 && p.z > z0 && p.z < z1
    }
    fn fire(&mut self) {
        self.fired = self.fired.wrapping_add(1);
        self.launch(self.fired);
        self.fx |= FX_TAP;
    }
    fn launch(&mut self, n: u8) {
        if self.rockets.len() < 6 {
            self.snd |= snd::ROCKET;
            self.rockets.push(Rocket { seed: n as u32 + 1, t: 0.0 });
        }
    }
    /// Lets the ball go. At [SWEET] it is exactly right; a little less or more falls short or too far.
    fn throw(&mut self, power: f32) {
        let from = self.me.p + dir(self.me.yaw) * 0.25 + v(0.0, 1.55, 0.0);
        let d = HOOP - from;
        let l = d.flat().max(0.4);
        // Close to the ring the ball has to go up steeply.
        let a = 1.02 + ((3.4 - l) * 0.18).clamp(0.0, 0.36);
        let g = 11.0;
        let s = (g * l * l / (2.0 * a.cos().powi(2) * (l * a.tan() - d.y).max(0.3))).sqrt() * (1.0 + (power - SWEET) * 0.42);
        self.ball = Ball { p: from, v: v(d.x / l * a.cos() * s, a.sin() * s, d.z / l * a.cos() * s), t: 0.001, worth: if l > FAR - 0.1 { 3 } else { 2 } };
        self.snd |= snd::THROW;
        self.fx |= FX_TAP;
    }
    fn fly(&mut self, dt: f32) {
        if self.ball.t <= 0.0 {
            return;
        }
        let was = self.ball.p.y;
        let b = &mut self.ball;
        b.t += dt;
        b.v.y -= 11.0 * dt;
        b.p = b.p + b.v * dt;
        // The board.
        if b.v.x > 0.0 && b.p.x > BOARD - BALL && b.p.x < BOARD + 0.3 && (b.p.z - HOOP.z).abs() < 1.05 && b.p.y > HOOP.y - 0.3 && b.p.y < HOOP.y + 1.2 {
            b.p.x = BOARD - BALL;
            b.v.x *= -0.55;
        }
        // The ring: the nearest point on its circle pushes the ball away.
        let d = v(b.p.x - HOOP.x, 0.0, b.p.z - HOOP.z);
        let l = d.flat();
        if l > 1e-3 {
            let q = b.p - (HOOP + d * (RING / l));
            let k = q.len();
            if k < BALL + 0.02 && k > 1e-4 {
                let n = q * (1.0 / k);
                b.p = b.p + n * (BALL + 0.02 - k);
                let along = b.v.dot(n);
                if along < -1.2 {
                    self.snd |= snd::RIM;
                }
                if along < 0.0 {
                    b.v = b.v - n * (along * 1.5);
                }
            }
        }
        if b.worth > 0 && was >= HOOP.y && b.p.y < HOOP.y && l < RING {
            self.score = (self.score + b.worth).min(31);
            b.worth = 0;
            b.v = v(b.v.x * 0.25, b.v.y * 0.6, b.v.z * 0.25);
            self.snd |= snd::SCORE;
            self.fx |= FX_GOOD;
        }
        let b = &mut self.ball;
        if b.p.y < DECK + BALL && b.v.y < 0.0 {
            if b.v.y < -1.0 {
                self.snd |= snd::BOUNCE;
            }
            b.p.y = DECK + BALL;
            b.v = v(b.v.x * 0.8, -b.v.y * 0.62, b.v.z * 0.8);
        }
        for (p, s, lo, hi) in [(&mut b.p.x, &mut b.v.x, -12.7, 12.7), (&mut b.p.z, &mut b.v.z, -9.7, 9.6)] {
            if *p < lo || *p > hi {
                *p = p.clamp(lo, hi);
                *s *= -0.6;
            }
        }
        if b.t > 2.3 {
            *b = Ball::default();
        }
    }
    /// The camera in the city: from the seat, or behind the car, turning with it and a little into the slide.
    fn follow(&mut self, dt: f32) {
        let i = self.me.ride as usize - 1;
        let (r, bike) = (self.rides[i], i == 1);
        if self.inside {
            if self.look <= 0.0 {
                let k = ease(3.5, dt);
                self.gaze = (self.gaze.0 * (1.0 - k), self.gaze.1 * (1.0 - k));
            }
            let t = drive::seat(&r, bike, self.me.role);
            self.eye = t.at(v(0.0, if bike { 0.96 } else { 1.00 }, -0.10));
            let (yaw, pitch) = (r.yaw + self.gaze.0, self.gaze.1 - 0.15);
            self.aim = self.eye + (dir(yaw) * pitch.cos() + v(0.0, pitch.sin(), 0.0)) * 5.0 - v(0.0, 0.55, 0.0);
            self.yaw = r.yaw.rem_euclid(TAU);
            return;
        }
        if self.look <= 0.0 {
            let slide = if r.forward() > 4.0 { turn(r.yaw, heading(r.v)).clamp(-0.9, 0.9) * 0.45 } else { 0.0 };
            self.yaw = (self.yaw + turn(self.yaw, r.yaw + slide) * ease(4.2, dt)).rem_euclid(TAU);
            self.pitch = lerp(self.pitch, 0.20, ease(2.5, dt));
        }
        let aim = r.p + v(0.0, 1.35, 0.0);
        // Stuck to the car along the road, soft up and down.
        self.aim = if (self.aim - aim).len() > 6.0 { aim } else { v(aim.x, lerp(self.aim.y, aim.y, ease(10.0, dt)), aim.z) };
        let back = -(dir(self.yaw) * self.pitch.cos()) + v(0.0, self.pitch.max(-0.1).sin(), 0.0);
        let full = (if bike { 5.0 } else { 6.2 } + r.speed() * 0.045) * self.zoom;
        let mut room = full;
        for k in 1..=24 {
            let d = full * k as f32 / 24.0;
            let q = self.aim + back * d;
            let hit = self.world.blocks.iter().any(|b| b.b.x - b.a.x + b.b.z - b.a.z > 0.9 && q.x > b.a.x - 0.2 && q.x < b.b.x + 0.2 && q.y < b.b.y + 0.2 && q.z > b.a.z - 0.2 && q.z < b.b.z + 0.2);
            if hit || q.y < DECK + 0.25 {
                room = (d - 0.3).max(1.4);
                break;
            }
        }
        self.dist = if room < self.dist { lerp(self.dist, room, ease(20.0, dt)) } else { lerp(self.dist, room, ease(if self.pinch > 0.0 { 16.0 } else { 3.0 }, dt)) };
        self.pinch -= dt;
        self.eye = self.aim + back * self.dist;
    }
    fn hearts(&self) -> bool {
        self.cuddling() || self.me.ride == 0 && self.me.hug > 0.0 && self.here() && self.foe.hug > 0.0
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
        if self.world.place >= 1 {
            // The city lights the edge of the night sky.
            horizon = mix(horizon, rgb(0x6A3F5C), night * 0.62);
            zenith = mix(zenith, rgb(0x14163A), night * 0.5);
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
        for (i, a) in [ta, tb].into_iter().enumerate().take(if self.world.place == 2 { 0 } else { 2 }) {
            let top = self.world.swings[i];
            let seat = top + v(0.0, -a.cos() * SWING_LEN, -a.sin() * SWING_LEN);
            let t = Tf::new(seat, 0.0, a, 0.0);
            m.cube(&t, v(-0.42, -0.07, -0.19), v(0.42, 0.0, 0.19), rgb(0xA8714C));
            for x in [-0.36, 0.36] {
                m.rod(&Tf::ID, top + v(x, 0.0, 0.0), t.at(v(x, -0.03, 0.0)), 0.022, 0.022, 5, rgb(0xE9D3AE));
            }
        }
        let from = m.v.len();
        // My own character hides when the camera has no room behind it.
        if (self.eye - (self.me.p + v(0.0, 0.9, 0.0))).len() > 1.0 {
            self.pet(m, &self.me, self.pose_of(&self.me), false);
        }
        if self.here() {
            self.pet(m, &self.foe, self.pose_of(&self.foe), self.foe.look.skin == self.me.look.skin);
        }
        if self.world.place == 2 {
            drive::lamplight(m, from, self.world.lamplit(self.me.p));
            for (i, r) in self.rides.iter().enumerate() {
                let n = i as u8 + 1;
                let on = self.me.ride == n || self.here() && self.foe.ride == n;
                if (r.p - self.eye).len() < 170.0 {
                    let from = m.v.len();
                    if i == 0 { drive::car(m, r, on) } else { drive::bike(m, r, on) }
                    drive::lamplight(m, from, self.world.lamplit(r.p));
                }
            }
            let f = (self.aim - self.eye).norm();
            for c in &self.cabs {
                let d = c.p - self.eye;
                let far = d.len();
                if far < 190.0 && (far < 14.0 || d.dot(f) > far * 0.35) {
                    let from = m.v.len();
                    c.draw(m, self.clock, far < 55.0);
                    drive::lamplight(m, from, self.world.lamplit(c.p));
                }
            }
        }
        if self.world.place == 1 {
            let col = [rgb(0xF08A4B), rgb(0x7FB6F0)];
            let mine = if self.ball.t > 0.0 { Some(self.ball.p) } else { self.on_court().then(|| self.hands(&self.me)) };
            let foe = self.foe_ball.filter(|_| self.here());
            for (p, c) in [(mine, col[0]), (foe, col[1])] {
                let Some(p) = p else { continue };
                let t = Tf::new(p, 0.0, self.t * 5.0, 0.0);
                m.egg(&t, V3::default(), v(BALL, BALL, BALL), 12, 0.0, c);
                for a in [0.0f32, PI / 2.0] {
                    let q = |i: usize| {
                        let (s, k) = (i as f32 / 14.0 * TAU).sin_cos();
                        v(k * a.cos(), s, k * a.sin()) * (BALL * 1.01)
                    };
                    for i in 0..14 {
                        m.rod(&t, q(i), q(i + 1), 0.009, 0.009, 3, rgb(0x4A2A2A));
                    }
                }
            }
        }
    }
    /// Where the ball is before it is thrown.
    fn hands(&self, b: &Body) -> V3 {
        b.p + dir(b.yaw) * lerp(0.46, 0.2, b.aim) + v(0.0, lerp(0.62, 1.55, b.aim), 0.0)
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
        if let Some(t) = self.saddle(b) {
            return (t.p, self.rides[b.ride as usize - 1].yaw, 0.0, true);
        }
        let Some(s) = self.world.seats.get((b.seat as usize).wrapping_sub(1)) else { return (b.p, b.yaw, 0.0, false) };
        match s.rest {
            Rest::Chair => (s.p, s.yaw, s.lean, true),
            Rest::Swing(i) => {
                let a = b.swing;
                (self.world.swings[i] + v(0.0, -a.cos() * SWING_LEN, -a.sin() * SWING_LEN), s.yaw, a, true)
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
        let riding = self.saddle(b);
        let at = riding.map_or(at, |t| t.then(&Tf::new(v(0.0, -0.14, 0.0), 0.0, 0.0, 0.0)));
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
            q.arm[i] = (swing - hug * 1.45 - hold * 0.5 - b.aim * 2.5, 0.30 + wave * (2.1 + (self.t * 11.0).sin() * 0.28) + hold * 1.9 - hug * 0.25);
            q.leg[i] = ((c * k).max(0.0) * 0.14 * run + if b.air { 0.05 } else { 0.0 }, s * k * 0.24 * run);
        }
        if riding.is_some() {
            let r = &self.rides[b.ride as usize - 1];
            // Ears in the wind, paws on the wheel, or round the one in front.
            q.ears = -(r.speed() / 30.0).min(1.0) * 0.5 + (self.t * 13.0).sin() * 0.05 * (r.speed() / 20.0).min(1.0);
            q.eyes = if b.hug > 0.6 && b.role == 1 { 0.1 } else { Pose::rest(self.t, b.look.skin).eyes };
            for (i, k) in [-1.0f32, 1.0].into_iter().enumerate() {
                let wave = if i == 1 { b.wave.clamp(0.0, 1.0) } else { 0.0 };
                q.arm[i] = match (b.ride, b.role) {
                    (_, 0) => (-1.28 - r.steer * k * 0.5, 0.10 + wave * 2.1),
                    (2, _) => (-1.35, 0.25 + wave * 2.0),
                    _ => (-0.35 - b.hug * 0.4, 0.28 + wave * (2.1 + (self.t * 11.0).sin() * 0.28)),
                };
            }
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
        let n = if self.world.place >= 1 { 0 } else { 26 + (self.wind * 40.0) as usize };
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
        if self.world.place == 2 {
            self.road(m, right, up);
        }
        let s = self.world.beside(self.me.p);
        let dry = self.world.place == 2 && s.1.abs() < 14.0 && s.0 > super::city::TUNNEL[0] && s.0 < super::city::TUNNEL[1];
        if self.rain > 0.05 && !dry {
            for i in 0..260 {
                let f = i as f32;
                let (x, z) = ((f * 12.9898).sin() * 43758.547, (f * 78.233).sin() * 24634.63);
                let (x, z) = (self.eye.x + (x - x.floor() - 0.5) * 26.0, self.eye.z + (z - z.floor() - 0.5) * 26.0);
                let y = 11.0 - (self.t * 13.0 + f * 0.731) % 12.0 + self.me.p.y.max(0.0);
                if self.world.place == 0 && x > -15.4 && x < 3.2 && z > -8.4 && z < 4.3 && y < 7.2 {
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
        if self.world.place == 2 {
            // The lamps and the cars are light enough.
        } else if self.world.place == 1 {
            self.flames(m, right, up);
            self.sparks(m, right, up);
        } else if night > 0.5 {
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
    /// The fire in the bowl, with a few sparks above it.
    fn flames(&self, m: &mut Mesh, right: V3, up: V3) {
        let c = FIRE + v(0.0, 0.42, 0.0);
        m.sway = 0.5;
        for i in 0..11 {
            let f = i as f32;
            let (a, k) = (f * 2.4, if i == 0 { 0.0 } else { 0.18 + 0.24 * (f * 1.7).sin().abs() });
            let p = c + v(a.cos() * k, 0.0, a.sin() * k);
            let h = (0.72 - k) * (0.8 + 0.3 * (self.t * (7.0 + f * 0.6) + f * 2.0).sin()) * (1.0 - self.rain * 0.4);
            let lean = right * ((self.t * 4.0 + f).sin() * 0.06 + self.wind * 0.05);
            let w = right * (0.15 - k * 0.1);
            m.flat([p - w, p + w, p + up * (h * 0.45) + lean + w * 0.8], rgb(0xFF7A2E), [0.75, 0.75, 0.6]);
            m.flat([p - w, p + up * (h * 0.45) + lean + w * 0.8, p + up * (h * 0.45) + lean - w * 0.8], rgb(0xFF7A2E), [0.75, 0.6, 0.6]);
            m.flat([p + up * (h * 0.45) + lean - w * 0.8, p + up * (h * 0.45) + lean + w * 0.8, p + up * h + lean * 2.0], rgb(0xFFC25A), [0.6, 0.6, 0.0]);
        }
        self.glow(m, c + v(0.0, 0.3, 0.0), 1.5, rgb(0xFF8A3C), 0.13, right, up);
        for i in 0..8 {
            let f = i as f32;
            let t = (self.t * 0.4 + f * 0.137) % 1.0;
            let p = c + v((f * 3.1 + t * 3.0).sin() * 0.35, 0.3 + t * 1.9, (f * 1.9 + t * 2.0).cos() * 0.35);
            self.glow(m, p, 0.035, rgb(0xFFB25A), 1.0 - t, right, up);
        }
        m.sway = 0.0;
    }
    /// Fireworks over the water.
    fn sparks(&self, m: &mut Mesh, right: V3, up: V3) {
        let hues = [rgb(0xFF5D86), rgb(0xFFC65E), rgb(0x7FD0FF), rgb(0xC79BFF), rgb(0xFFF1E0), rgb(0x8EF0B4)];
        m.sway = 1.0;
        for k in &self.rockets {
            let mut r = Rng::new(k.seed.wrapping_mul(7919));
            r.next();
            let top = v(r.range(-24.0, 24.0), r.range(9.0, 17.0), r.range(-56.0, -42.0));
            let (c1, c2) = (hues[(r.next() % 6) as usize], hues[(r.next() % 6) as usize]);
            let heart = k.seed % 3 == 0;
            if k.t < RISE {
                let u = k.t / RISE;
                let e = 1.0 - (1.0 - u) * (1.0 - u);
                let from = ROCKETS + v(0.0, 0.9, 0.0);
                let at = |e: f32| from.lerp(top, e) + v(0.0, (e * PI).sin() * 3.0, 0.0);
                let (p, q) = (at(e), at((e - 0.09).max(0.0)));
                let w = right * 0.1;
                m.flat([p - w, p + w, q], rgb(0xFFE2A8), [0.9, 0.9, 0.0]);
                self.glow(m, p, 0.35, rgb(0xFFE2A8), 0.9, right, up);
                continue;
            }
            let t = k.t - RISE;
            let fade = (1.0 - t / 2.4).clamp(0.0, 1.0);
            if t < 0.25 {
                self.glow(m, top, 9.0, c1, 0.35 * (1.0 - t * 4.0), right, up);
            }
            let reach = 10.0 * (1.0 - (-t * 2.3).exp());
            let many = 84;
            for i in 0..many {
                let f = i as f32;
                let d = if heart {
                    let a = f / many as f32 * TAU;
                    v(a.sin().powi(3), (13.0 * a.cos() - 5.0 * (2.0 * a).cos() - 2.0 * (3.0 * a).cos() - (4.0 * a).cos()) / 17.0, 0.0)
                } else {
                    let y = 1.0 - 2.0 * (f + 0.5) / many as f32;
                    let (s, c) = (f * 2.399_963).sin_cos();
                    let w = (1.0 - y * y).sqrt();
                    v(c * w, y, s * w) * if i % 3 == 0 { 0.62 } else { 1.0 }
                };
                let at = |k: f32| top + d * (reach * k) - v(0.0, t * t * 1.1, 0.0);
                let (p, q) = (at(1.0), at((1.0 - 0.34 * (1.0 - t * 0.4)).clamp(0.0, 1.0)));
                let twinkle = if t > 1.1 { 0.45 + 0.55 * (self.t * 23.0 + f * 1.7).sin() } else { 1.0 };
                let a = fade * twinkle.max(0.0);
                let c = if i % 3 == 0 { c2 } else { c1 };
                let along = (p - q).norm();
                let w = along.cross((self.eye - p).norm()).norm() * 0.2;
                m.flat([p - w, p + w, q], c, [a, a, 0.0]);
                let s = 0.26;
                m.flat([p - right * s, p + up * s, p + right * s], c, [a; 3]);
                m.flat([p - right * s, p + right * s, p - up * s], c, [a; 3]);
            }
        }
        m.sway = 0.0;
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
        let goal = hour(self.mode, self.clock, self.world.place);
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

        if self.world.place == 2 {
            self.roll(dt, inp.x, inp.buttons);
            if self.foe.ride > 0 && self.here() {
                self.foe_to = self.saddle(&self.foe).map_or(self.foe_to, |t| t.p);
                self.foe.p = self.foe_to;
            }
            if self.me.ride > 0 {
                self.me.hug = if self.cuddling() { (self.me.hug + dt * 4.0).min(HUG * 0.5) } else { 0.0 };
            }
            if self.beside_me() {
                self.foe.hug = if self.cuddle { (self.foe.hug + dt * 2.0).min(HUG * 0.5) } else { 0.0 };
            }
        }
        let act = self.action();
        // The ball: hold to gather strength, let go to throw.
        if let Some(c) = self.charge {
            if act != 4 {
                self.charge = None;
            } else if inp.buttons & BTN_A == 0 {
                self.charge = None;
                self.throw(bar(c));
            } else {
                self.charge = Some(c + dt);
            }
        }
        self.me.aim = lerp(self.me.aim, if self.charge.is_some() || self.ball.t > 0.0 && self.ball.t < 0.3 { 1.0 } else { 0.0 }, ease(14.0, dt));
        self.foe.aim = lerp(self.foe.aim, if self.foe_aim { 1.0 } else { 0.0 }, ease(12.0, dt));
        self.fly(dt);
        if let Some(p) = self.foe_ball {
            let to = self.foe_ball_to.unwrap_or_else(|| self.hands(&self.foe));
            self.foe_ball = Some(if (to - p).len() > 5.0 { to } else { p.lerp(to, ease(16.0, dt)) });
        }
        self.pause = (self.pause - dt).max(0.0);
        for k in &mut self.rockets {
            if k.t < RISE && k.t + dt >= RISE {
                self.snd |= snd::BURST;
            }
            k.t += dt;
        }
        self.rockets.retain(|k| k.t < 3.7);
        self.want_t -= dt;
        if self.want_t <= 0.0 || pull > 0.5 && act < 6 {
            self.want = 0;
        }
        // First to 21: we celebrate for a moment, then both start again.
        if self.won.1 > 0.0 {
            let (a, b) = ((self.won.1 * 2.5) as i32, ((self.won.1 - dt) * 2.5) as i32);
            self.won.1 -= dt;
            if a != b && self.won.1 > 1.0 {
                self.launch((a as u8).wrapping_mul(3));
            }
            if self.won.1 <= 0.0 {
                self.won = (0, 0.0);
                self.score = 0;
            }
        } else if self.score >= GOAL || self.here() && self.foe_score >= GOAL && self.pause <= 0.0 {
            self.won = (if self.score >= GOAL { 1 } else { 2 }, 5.0);
            // The other phone needs a moment to start again too.
            self.pause = 8.0;
            self.snd |= if self.won.0 == 1 { snd::WIN } else { snd::LOSE };
            self.fx |= FX_GOOD;
        }

        if press & BTN_A != 0 && !(self.me.ride > 0 && self.me.role == 0) {
            match act {
                11 | 12 => {
                    let i = if self.me.ride > 0 { Some(self.me.ride as usize - 1) } else { self.at_hand().map(|a| a.0) };
                    if let Some(i) = i {
                        self.board(i, (act == 12) as u8);
                    }
                }
                13 => self.get_out(),
                3 => {
                    self.stand();
                    self.fx |= FX_TAP;
                }
                1 | 2 => {
                    self.me.seat = self.free_seat().map_or(0, |i| i as u8 + 1);
                    (self.me.swing, self.spin, self.chase, self.me.hug) = (0.0, 0.0, 0.0, 0.0);
                    self.fx |= FX_LAND | FX_TAP;
                    self.snd |= snd::SIT;
                }
                4 => {
                    if self.ball.t <= 0.0 && self.won.1 <= 0.0 {
                        self.charge = Some(0.0);
                    }
                }
                5 => self.fire(),
                6..=10 => {
                    self.want = act - 5;
                    self.want_t = 25.0;
                    self.fx |= FX_TAP;
                }
                _ if !self.me.air => {
                    self.vel.y = if self.me.swim { 6.4 } else { 6.9 };
                    self.me.air = true;
                    self.fx |= FX_TAP;
                    self.snd |= snd::JUMP;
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
                self.snd |= snd::HUG;
            }
        }
        if let Some(t) = self.saddle(&self.me) {
            self.me.p = t.p;
            self.me.yaw = self.rides[self.me.ride as usize - 1].yaw;
            self.me.speed = 0.0;
        } else if let Some(s) = self.world.seats.get((self.me.seat as usize).wrapping_sub(1)) {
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
                self.me.p = self.world.swings[i] + v(0.0, -self.me.swing.cos() * SWING_LEN, -self.me.swing.sin() * SWING_LEN);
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
                want = (f * inp.y + r * inp.x) * (WALK * if self.me.swim { 0.6 } else if self.charge.is_some() { 0.3 } else { 1.0 });
            }
            let k = ease(if self.me.air { 4.0 } else { 13.0 }, dt);
            self.vel.x += (want.x - self.vel.x) * k;
            self.vel.z += (want.z - self.vel.z) * k;
            self.vel.y += GRAV * dt;
            let sp = self.vel.flat();
            if sp > 0.3 && self.me.hug <= 0.0 {
                self.me.yaw += turn(self.me.yaw, heading(self.vel)) * ease(11.0, dt);
            }
            if self.charge.is_some() {
                self.me.yaw += turn(self.me.yaw, heading(HOOP - self.me.p)) * ease(14.0, dt);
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
            let water = if self.world.place >= 1 { -99.0 } else if pool { POOL_Y } else if p.z < -9.0 || p.x.abs() > 20.0 { SEA } else { -99.0 };
            // Deep enough to float: the water holds you with your shoulders out.
            let dry = !self.me.swim;
            self.me.swim = y < water - 0.75 && p.y < water + 0.1;
            if dry && self.me.swim {
                self.snd |= snd::SPLASH;
            }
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
                p = self.world.start;
                self.vel = V3::default();
            }
            self.me.p = p;
            self.me.speed = sp;
            let was = self.me.step;
            self.me.step += sp * dt * 2.9;
            if (was / PI) as u32 != (self.me.step / PI) as u32 && sp > 0.6 && !self.me.air && !self.me.swim {
                self.snd |= if self.floor(self.me.p).1 { snd::GRASS } else if self.world.place == 2 && !self.world.paved(self.me.p) { snd::GRASS } else if self.world.place == 2 || self.world.place == 1 && self.me.p.z > 0.0 { snd::STONE } else { snd::WOOD };
            }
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

        // While you throw, the camera turns to the ring by itself, a little from the side so the pet is not in the way.
        if self.charge.is_some() || self.ball.t > 0.0 && self.ball.t < 1.5 {
            let to = heading(HOOP - self.me.p);
            self.yaw = (self.yaw + turn(self.yaw, to + 0.16) * ease(5.0, dt)).rem_euclid(TAU);
            self.pitch = lerp(self.pitch, 0.08, ease(4.0, dt));
        }

        if self.me.ride > 0 {
            self.follow(dt);
            return;
        }
        // The camera sits behind you and comes closer when a wall is in the way.
        let (p, _, _, sit) = self.pose_of(&self.me);
        let aim = p + v(0.0, if sit { 0.95 } else { 1.25 }, 0.0);
        self.aim = if (self.aim - aim).len() > 4.0 { aim } else { self.aim.lerp(aim, ease(16.0, dt)) };
        let back = -(dir(self.yaw) * self.pitch.cos()) + v(0.0, self.pitch.sin(), 0.0);
        let full = if sit { 5.2 } else { 6.0 } * self.zoom;
        let mut room = full;
        for i in 1..=40 {
            let d = full * i as f32 / 40.0;
            let q = self.aim + back * d;
            let hit = self.world.blocks.iter().any(|b| {
                !b.glass && b.b.x - b.a.x + b.b.z - b.a.z > 0.9 && q.x > b.a.x - 0.2 && q.x < b.b.x + 0.2 && q.y > b.a.y - 0.2 && q.y < b.b.y + 0.2 && q.z > b.a.z - 0.2 && q.z < b.b.z + 0.2
            });
            let low = if self.world.place == 2 { DECK } else if self.world.place == 1 { if q.x.abs() < 13.4 && q.z.abs() < 10.4 { DECK } else { -50.0 } } else if q.x > -15.0 && q.x < 12.0 && q.z > -9.0 && q.z < 6.0 { DECK } else { self.land(q.x, q.z).max(SEA) } + 0.2;
            if hit || q.y < low {
                room = (d - 0.25).max(0.5);
                break;
            }
        }
        self.dist = if room < self.dist { lerp(self.dist, room, ease(22.0, dt)) } else { lerp(self.dist, room, ease(if self.pinch > 0.0 { 16.0 } else { 3.0 }, dt)) };
        self.pinch -= dt;
        self.eye = self.aim + back * self.dist;
    }
    fn draw(&self, _d: &mut Draw) {}
    fn scene(&self, _d: &mut Draw) {}
    fn camera(&self, aspect: f32) -> (V3, V3, f32) {
        let fast = if self.me.ride > 0 { (self.rides[self.me.ride as usize - 1].speed() / 32.0).min(1.0) * 0.16 + if self.inside { 0.10 } else { 0.0 } } else { 0.0 };
        (self.eye, self.aim + v(0.0, 0.25, 0.0), if aspect < 0.8 { 1.12 } else { 0.85 } + fast)
    }
    fn look(&self) -> Look {
        let s = self.sky();
        Look { top: s.zenith, low: s.horizon, fog: 0.004 }
    }
    fn pack(&self, w: &mut Wr) {
        let m = &self.me;
        let big = reach(self.world.place);
        w.f(m.p.x, big);
        w.f(m.p.y, 40.0);
        w.f(m.p.z, big);
        w.f(turn(0.0, m.yaw), 4.0);
        w.f(m.swing, 2.0);
        w.u8(m.seat);
        w.u8((m.hug / HUG * 255.0) as u8);
        w.u8(m.look.skin | (m.swim as u8) << 1 | (m.air as u8) << 2 | ((m.wave > 0.0) as u8) << 3 | self.mode << 4);
        w.u8(self.mode_seq);
        for i in m.look.wear {
            w.u8(i as u8);
        }
        // Since the rooftop. Older apps stop reading before this.
        let ball = if self.ball.t > 0.0 { 2 } else { self.on_court() as u8 };
        w.u8(self.world.place & 1 | self.want << 1 | ball << 4 | ((m.aim > 0.5) as u8) << 6 | self.world.place >> 1 << 7);
        w.u8(self.fired);
        w.u8(self.score);
        if ball == 2 {
            w.f(self.ball.p.x, 40.0);
            w.f(self.ball.p.y, 40.0);
            w.f(self.ball.p.z, 40.0);
        }
        if self.world.place == 2 {
            w.u8(m.ride | m.role << 2 | (self.cuddle as u8) << 3 | self.cuddle_seq << 4 | ((self.honk > 0.0) as u8) << 7);
            // One vehicle at a time: the one I drive nearly always, another I left somewhere now and then.
            let turn = (self.t * 15.0) as u32;
            let mine = (m.ride > 0 && m.role == 0).then(|| m.ride as usize - 1);
            let i = match mine {
                Some(i) if turn % 9 != 0 || !self.mine[1 - i] => Some(i),
                Some(i) => Some(1 - i),
                None => [turn as usize % 2, 1 - turn as usize % 2].into_iter().find(|i| self.mine[*i]),
            };
            let Some(i) = i else { return w.u8(0) };
            let r = &self.rides[i];
            w.u8(i as u8 + 1 | (r.brake as u8) << 2 | (r.hand as u8) << 3 | (((r.gas * 3.0) as u8).min(3)) << 4 | ((r.slip * 3.0) as u8).min(3) << 6);
            w.u8(r.seq);
            w.u8(self.coin);
            w.f(r.p.x, big);
            w.f(r.p.z, big);
            w.f(turn_of(r.yaw), 4.0);
            w.f(r.v.x, 60.0);
            w.f(r.v.z, 60.0);
            w.u8((r.steer / 0.7 * 100.0) as i8 as u8);
            w.u8((r.r / 3.3 * 100.0) as i8 as u8);
        }
    }
    fn unpack(&mut self, r: &mut Rd) {
        if r.0.len() < 14 {
            return;
        }
        // The place comes late in the packet, but everything before it depends on it.
        let more = r.0.get(18).copied();
        self.foe_old = more.is_none();
        let more = more.unwrap_or(0);
        let was_here = self.here();
        self.foe_place = more & 1 | more >> 7 << 1;
        let big = reach(self.foe_place);
        let together = self.foe_place == self.world.place;
        let fresh = together && !was_here;
        self.foe_to = v(r.f(big), r.f(40.0), r.f(big));
        self.foe_yaw = r.f(4.0);
        let swing = r.f(2.0);
        let seat = r.u8();
        let hug = r.u8() as f32 / 255.0 * HUG;
        let bits = r.u8();
        let seq = r.u8();
        self.foe.swing = if self.foe.seat == seat { lerp(self.foe.swing, swing, 0.6) } else { swing };
        self.foe.seat = if seat as usize <= self.world.seats.len() { seat } else { 0 };
        // A hug that has just begun on the other phone begins here too, if we are close.
        if together && self.me.ride == 0 && self.foe.ride == 0 && hug > HUG - 1.0 && self.foe.hug <= 0.0 && self.me.hug <= 0.0 && (self.foe_to - self.me.p).len() < 2.6 {
            if self.me.seat > 0 {
                self.stand();
            }
            self.me.hug = hug;
            self.fx |= FX_GOOD | FX_HIT;
            self.snd |= snd::HUG;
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
            self.voice(bits & 1);
        }
        r.u8();
        let fired = r.u8();
        self.foe_want = more >> 1 & 7;
        self.foe_score = r.u8().min(31);
        if together {
            self.foe_aim = more >> 6 & 1 != 0;
            self.foe_ball_to = (more >> 4 & 3 == 2).then(|| v(r.f(40.0), r.f(40.0), r.f(40.0)));
            self.foe_ball = (more >> 4 & 3 != 0).then(|| self.foe_ball.unwrap_or_else(|| self.hands(&self.foe)));
            if self.foe_fired.is_some_and(|n| n != fired) {
                self.launch(fired);
            }
        } else {
            self.foe.seat = 0;
            self.foe_ball = None;
            self.foe.ride = 0;
        }
        if together && self.foe_place == 2 {
            self.hear_ride(r);
        }
        self.foe_fired = Some(fired);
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
            if (self.foe_to - self.me.p).flat() < 0.5 && self.me.seat == 0 && self.me.ride == 0 {
                self.me.p.x += 1.1;
            }
            self.fx |= FX_GOOD;
            self.snd |= snd::MEET;
            self.voice(bits & 1);
        }
        self.foe_age = 0.0;
    }
    fn outcome(&self) -> Option<Outcome> {
        None
    }
    /// Where the partner's name goes (-1..1, or 9 when out of sight), what the button does, and
    /// bits. b: partner here, close enough to hug, in the other place, on an old app, 4 bits strength of the throw (0 = none),
    /// 5 bits my points, 5 bits theirs, on the court, 2 bits who won. 2 bits who won, whether we share a
    /// vehicle, 2 bits my partner's place. c: 2 bits sky, 2 bits the place, 3 bits the game I ask for, 3 bits theirs, 2 bits my vehicle, riding along, seen from
    /// the seat, 8 bits km/h, cuddling, and whether the car is too far away.
    fn hud(&self) -> Hud {
        let s = if self.here() { self.screen(self.pose_of(&self.foe).0 + v(0.0, if self.foe.look.skin == 0 { 2.0 } else { 1.75 }, 0.0)) } else { None };
        let d = (self.foe.p - self.me.p).len();
        let away = self.foe_age < GONE && !self.here();
        let power = self.charge.map_or(0, |c| 1 + (bar(c) * 14.0) as u32);
        let bits = self.here() as u32 | ((self.here() && d < 7.0) as u32) << 1 | (away as u32) << 2 | ((self.foe_age < GONE && self.foe_old) as u32) << 3
            | power << 4 | (self.score as u32) << 8 | (if self.here() { self.foe_score as u32 } else { 0 }) << 13 | (self.on_court() as u32) << 18 | (self.won.0 as u32) << 19 | (self.beside_me() as u32) << 21 | (self.foe_place as u32) << 22;
        let fast = if self.me.ride > 0 { (self.rides[self.me.ride as usize - 1].speed() * 3.6) as u32 } else { 0 };
        let c = self.mode as u32 | (self.world.place as u32) << 2 | (self.want as u32) << 4 | (if self.here() { self.foe_want as u32 } else { 0 }) << 7
            | (self.me.ride as u32) << 10 | (self.me.role as u32) << 12 | (self.inside as u32) << 13 | fast.min(255) << 14 | (self.cuddling() as u32) << 22 | (self.lost() as u32) << 23;
        Hud { mine: s.map_or(9.0, |q| q.0), theirs: s.map_or(9.0, |q| q.1), a: self.action() as f32, b: bits as f32, c: c as f32 }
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

    #[test]
    fn the_camera_zooms_within_limits_and_things_can_be_heard() {
        let mut h = Home::at(Pet::default(), 1);
        h.ask(8, 0.0, 0.0);
        h.ask(7, 0.0, 4.0);
        for (wider, want) in [(1.3, ZOOM[0]), (0.7, ZOOM[1])] {
            for _ in 0..30 {
                h.ask(14, wider, 0.0);
                run(&mut h, 0.05, Input::default());
            }
            assert!((h.zoom - want).abs() < 1e-3);
            run(&mut h, 1.5, Input::default());
            let d = (h.eye - h.aim).len();
            assert!(d > 1.5 && d < 6.0 * ZOOM[1] + 0.1, "{d}");
        }
        h.ask(14, f32::NAN, 0.0);
        assert!(h.zoom.is_finite());
        h.ask(15, 0.0, 0.0);
        run(&mut h, 1.0, Input { y: 1.0, ..Input::default() });
        let heard = h.ask(15, 0.0, 0.0) as u32;
        assert!(heard & (snd::STONE | snd::WOOD) != 0 && heard & snd::GRASS == 0, "{heard}");
        assert_eq!(h.ask(15, 0.0, 0.0), 0);
        h.ask(12, 0.0, 0.0);
        run(&mut h, 1.5, Input::default());
        let heard = h.ask(15, 0.0, 0.0) as u32;
        assert!(heard & snd::ROCKET != 0 && heard & snd::BURST != 0);
    }
    fn run(h: &mut Home, secs: f32, inp: Input) {
        for _ in 0..(secs * 60.0) as usize {
            h.step(STEP, inp);
            assert!(h.me.p.x.is_finite() && h.eye.x.is_finite() && h.me.p.y > -3.0 && h.me.p.y < 12.0);
        }
    }
    fn tell(a: &Home, b: &mut Home) {
        let mut q = Vec::new();
        a.pack(&mut Wr(&mut q));
        assert!(q.len() <= 40, "{}", q.len());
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
    #[test]
    fn the_roof_holds_and_every_seat_lets_go() {
        let mut h = Home::at(Pet::default(), 1);
        for k in 0..16 {
            h.yaw = k as f32 * 2.4;
            run(&mut h, 1.5, Input { x: 0.0, y: 1.0, buttons: (k % 2) as u8 });
            assert!(h.me.p.y > DECK - 0.1 && h.me.p.x.abs() < 13.0 && h.me.p.z.abs() < 10.0, "{:?}", h.me.p);
        }
        for i in 0..h.world.seats.len() {
            let mut h = Home::at(Pet::default(), 1);
            h.me.seat = i as u8 + 1;
            run(&mut h, 0.3, Input::default());
            h.step(STEP, Input { x: 0.0, y: 0.0, buttons: BTN_A });
            run(&mut h, 1.0, Input::default());
            let a = h.me.p;
            for k in 0..8 {
                h.yaw = k as f32 * 0.78;
                run(&mut h, 0.4, Input { x: 0.0, y: 1.0, buttons: 0 });
            }
            assert!((h.me.p - a).len() > 0.2, "seat {i} leaves you stuck at {a:?}");
        }
        for (i, m) in MACHINES.into_iter().enumerate() {
            let mut h = Home::at(Pet::default(), 1);
            go(&mut h, m.x, m.z - 1.3);
            assert_eq!(h.action(), 6 + i as u8);
        }
    }
    #[test]
    fn a_good_throw_goes_in_from_anywhere() {
        let (mut best, mut n) = (0, 0);
        for i in 0..40 {
            let mut h = Home::at(Pet::default(), 1);
            h.me.p = v(4.0 + (i % 8) as f32 * 0.9, DECK, -0.4 + (i / 8) as f32 * 1.8);
            h.me.yaw = heading(HOOP - h.me.p);
            for (k, power) in [SWEET, 0.2, 1.0].into_iter().enumerate() {
                h.score = 0;
                h.throw(power);
                run(&mut h, 2.5, Input::default());
                if k == 0 {
                    assert!(h.score >= 2, "missed from {:?}", h.me.p);
                } else {
                    n += 1;
                    best += (h.score > 0) as i32;
                }
            }
        }
        println!("bad throws that still went in: {best} of {n}");
        assert!(best * 3 < n);
    }
    fn both(a: &mut Home, b: &mut Home, secs: f32, ia: Input, ib: Input) {
        for i in 0..(secs * 60.0) as usize {
            a.step(STEP, ia);
            b.step(STEP, ib);
            if i % 4 == 0 {
                tell(a, b);
                tell(b, a);
            }
        }
    }
    #[test]
    fn we_drive_together() {
        let (mut a, mut b) = (Home::at(Pet::default(), 2), Home::at(Pet { skin: 1, ..Pet::default() }, 2));
        let (none, go_in) = (Input::default(), Input { buttons: BTN_A, ..Input::default() });
        a.me.p = a.rides[0].p + v(-1.7, 0.0, 0.0);
        b.me.p = b.rides[0].p + v(1.7, 0.0, 0.0);
        both(&mut a, &mut b, 0.5, none, none);
        assert_eq!((a.action(), b.action()), (11, 11));
        both(&mut a, &mut b, 0.2, go_in, none);
        both(&mut a, &mut b, 0.5, none, none);
        assert_eq!((a.me.ride, a.me.role, b.action()), (1, 0, 12));
        both(&mut a, &mut b, 0.2, none, go_in);
        both(&mut a, &mut b, 0.3, none, none);
        assert!(a.beside_me() && b.beside_me() && b.me.role == 1);
        both(&mut a, &mut b, 4.0, Input { buttons: drive::GAS, ..none }, none);
        let (p, q) = (a.rides[0], b.rides[0]);
        assert!((p.p - PARKED[0]).len() > 8.0 && (p.p - q.p).len() < 1.5, "{:?} {:?}", p.p, q.p);
        b.ask(3, 0.0, 0.0);
        both(&mut a, &mut b, 1.0, none, none);
        assert!(a.cuddling() && b.cuddling() && a.me.hug > 1.0);
        a.ask(3, 0.0, 0.0);
        both(&mut a, &mut b, 1.0, none, none);
        assert!(!a.cuddling() && !b.cuddling());
        // The driver gets out, and the other one slides over.
        a.ask(17, 0.0, 0.0);
        both(&mut a, &mut b, 2.0, none, none);
        assert_eq!((a.me.ride, b.action()), (0, 11));
        both(&mut a, &mut b, 0.2, none, go_in);
        both(&mut a, &mut b, 2.0, none, Input { buttons: drive::BRAKE, ..none });
        assert!(b.me.role == 0 && b.mine[0] && !a.mine[0]);
        assert!((a.rides[0].p - b.rides[0].p).len() < 1.0);
        // Each can also drive their own.
        a.me.p = a.rides[1].p + v(-1.2, 0.0, 0.0);
        both(&mut a, &mut b, 0.2, go_in, none);
        both(&mut a, &mut b, 1.0, none, none);
        assert_eq!((a.me.ride, b.foe.ride, b.foe.role), (2, 2, 0));
    }
    #[test]
    fn both_at_the_wheel_at_once() {
        for k in 0..2 {
            let (mut a, mut b) = (Home::at(Pet::default(), 2), Home::at(Pet::default(), 2));
            (a.coin, b.coin) = if k == 0 { (3, 9) } else { (9, 3) };
            a.me.p = a.rides[0].p + v(-1.7, 0.0, 0.0);
            b.me.p = b.rides[0].p + v(1.7, 0.0, 0.0);
            both(&mut a, &mut b, 0.3, Input::default(), Input::default());
            let go_in = Input { buttons: BTN_A, ..Input::default() };
            both(&mut a, &mut b, 0.05, go_in, go_in);
            both(&mut a, &mut b, 1.0, Input::default(), Input::default());
            assert_eq!((a.me.ride, b.me.ride, a.me.role + b.me.role), (1, 1, 1));
            assert!(a.mine[0] != b.mine[0]);
        }
    }
    #[test]
    fn the_city_takes_anything() {
        let mut h = Home::at(Pet::default(), 2);
        let mut r = Rng::new(5);
        let t = std::time::Instant::now();
        for k in 0..6000 {
            if k % 7 == 0 {
                let b: Vec<u8> = (0..r.next() % 44).map(|_| r.next() as u8).collect();
                h.unpack(&mut Rd(&b));
            }
            let b = if r.f() < 0.1 { r.next() as u8 } else { drive::GAS };
            h.step(STEP, Input { x: r.range(-1.0, 1.0), y: r.range(-1.0, 1.0), buttons: b });
            if r.f() < 0.02 {
                h.ask([3, 17, 18, 19, 20, 21, 1][(r.next() % 7) as usize], r.range(-2.0, 2.0), r.range(-2.0, 2.0));
            }
            assert!(h.me.p.x.is_finite() && h.eye.x.is_finite() && h.me.p.x.abs() < 400.0);
        }
        println!("{:?} a step in the city", t.elapsed() / 6000);
        let mut h = Home::at(Pet::default(), 2);
        h.board(0, 0);
        let (mut a, mut b, mut most) = (Mesh::new(), Mesh::new(), 0);
        let t = std::time::Instant::now();
        for _ in 0..300 {
            h.step(STEP, Input { x: 0.1, y: 0.0, buttons: drive::GAS });
            a.v.clear();
            b.v.clear();
            h.bodies(&mut a);
            h.air(&mut b, v(1.0, 0.0, 0.0), v(0.0, 1.0, 0.0));
            most = most.max(a.v.len() / 3);
        }
        println!("{} triangles standing, {most} moving, {:?} a frame", h.world.solid.v.len() / 3, t.elapsed() / 300);
        // Far from the car it can be called.
        h.ask(17, 0.0, 0.0);
        h.me.p = v(-56.0, DECK, 30.0);
        h.rides[1].p = v(100.0, DECK, 0.0);
        h.rides[0].p = v(100.0, DECK, 20.0);
        assert!(h.lost());
        h.ask(20, 0.0, 0.0);
        assert!(!h.lost() && (h.rides[0].p - h.me.p).flat() < 9.0);
    }
    #[test]
    fn two_places_and_an_old_app() {
        let (mut a, mut b) = (Home::new(Pet::default()), Home::new(Pet::default()));
        tell(&a, &mut b);
        assert!(b.here());
        a.ask(10, 1.0, 0.0);
        tell(&a, &mut b);
        assert!(!b.here() && b.hud().b as u32 & 4 != 0);
        b.ask(10, 1.0, 0.0);
        tell(&a, &mut b);
        tell(&b, &mut a);
        assert!(a.here() && b.here());
        a.score = 21;
        a.ask(12, 0.0, 0.0);
        a.ask(11, 2.0, 0.0);
        for i in 0..60 * 12 {
            a.step(STEP, Input::default());
            b.step(STEP, Input::default());
            if i % 4 == 0 {
                tell(&a, &mut b);
                tell(&b, &mut a);
            }
            if i == 30 {
                assert_eq!((a.won.0, b.won.0, b.rockets.len() > 0, b.foe_want), (1, 2, true, 3));
            }
        }
        assert_eq!((a.score, b.score, a.won.0, b.won.0), (0, 0, 0, 0));
        // What an app from before the rooftop sends ends after the clothes.
        let mut q = Vec::new();
        a.pack(&mut Wr(&mut q));
        b.unpack(&mut Rd(&q[..18]));
        assert!(!b.here() && b.foe_old);
        let (mut m, t) = (Mesh::new(), std::time::Instant::now());
        b.fire();
        b.rockets[0].t = 1.6;
        b.bodies(&mut m);
        b.air(&mut m, v(1.0, 0.0, 0.0), v(0.0, 1.0, 0.0));
        let w = &b.world;
        println!("roof: {} solid, {} glass, {} water, {} moving, {:?}", w.solid.v.len() / 3, w.glass.v.len() / 3, w.water.v.len() / 3, m.v.len() / 3, t.elapsed());
        let t = std::time::Instant::now();
        World::build(1);
        println!("built in {:?}", t.elapsed());
        assert!(w.solid.v.len() / 3 < 90_000);
    }
}
