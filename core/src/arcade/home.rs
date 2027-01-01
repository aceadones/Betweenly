//! Hangout: no winning and no losing, just a place to be together. Walk, sit, swing, swim and hug.
//!
//! Each phone moves its own character. The time of day and the weather come from the clock, so both phones see the
//! same sky without sending anything.
use super::city::PARKED;
use super::draw::{mix, rgb, Col, Draw};
use super::drive::{self, is_bike, Cab, Ride, RIDES};
use super::heli::{self, HELI};
use super::kid::{Kid, Lead};
use super::math::*;
use super::mesh::{Mesh, Tf};
use super::pet::{self, Look as Pet, Pose};
use super::penthouse::{LEAPS, LEVELS, PEAK};
use super::roof;
use super::shops;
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
    /// Hanging from the parachute.
    chute: bool,
    /// What I carry or have on my plate (see [shops::food]), whether it is for both of us, and the bites I took of it.
    food: u8,
    share: bool,
    bites: u8,
    /// Counts down while chewing.
    chew: f32,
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
    pub const BITE: u32 = 1 << 21;
    pub const DING: u32 = 1 << 22;
    pub const CHUTE: u32 = 1 << 23;
    pub const SWITCH: u32 = 1 << 24;
    pub const CURTAIN: u32 = 1 << 25;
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
    /// 0 = by itself, 1 = noon, 2 = sunset, 3 = night. Whoever changed it last decides for both.
    mode: u8,
    mode_seq: u8,
    hour: f32,
    wind: f32,
    rain: f32,
    chase: f32,
    fixed: Option<(f32, f32)>,
    /// The partner's app is from before everything became one world.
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
    /// Paper lanterns on their way up: where, for how long, and a number for the colour. The last bit of `lamps` flips with each of mine.
    lanterns: Vec<(V3, f32, u8)>,
    lamps: u8,
    foe_lamps: Option<u8>,
    /// What is switched in our homes, for both of us: 1 lights off, 2 curtains closed, 4 door closed.
    room: u8,
    room_seq: u8,
    /// How far the lights, the curtains and the door have got, 0 to 1.
    eased: [f32; 3],
    /// Just jumped off an edge: nothing holds me back for a moment.
    leap: f32,
    fired: u8,
    foe_fired: Option<u8>,
    pause: f32,
    rides: [Ride; RIDES],
    /// I was the last to drive it, so my phone says where it is.
    mine: [bool; RIDES],
    /// Where my partner's phone says a vehicle is now.
    told: [Option<Ride>; RIDES],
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
    kid: Kid,
    /// For how long nobody has been near the helicopter.
    alone: f32,
    ended: [V3; RIDES * 2],
    view: Cell<[f32; 16]>,
}

fn parked() -> [Ride; RIDES] {
    PARKED.map(|p| Ride { p, ..Ride::default() })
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
        // By itself it is evening: mostly night, with a sunset now and then.
        _ => {
            let k = 0.5 - 0.5 * (clock / DAY * std::f64::consts::TAU).cos() as f32;
            0.645 + 0.215 * (k * 2.4).min(1.0)
        }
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

/// How far the world reaches from its middle and up, for the packets, and the number that says it is this world.
const FARTHEST: f32 = 400.0;
const HIGHEST: f32 = 120.0;
const JOINED: u8 = 3;
/// A spot on the roof, in the world.
const fn up(p: V3) -> V3 {
    v(p.x + ROOF.x, p.y + ROOF.y, p.z + ROOF.z)
}
const HOOP: V3 = up(roof::HOOP);
const FIRE: V3 = up(roof::FIRE);
const ROCKETS: V3 = up(roof::ROCKETS);
/// The hinges of our two bedroom doors, in the penthouse and by the sea.
const DOORS: [V3; 2] = [v(17.0, LEVELS[1], 24.12), v(super::mansion::HINGE.x + SEASIDE.x, super::mansion::HINGE.y, super::mansion::HINGE.z + SEASIDE.z)];
const BOARD: f32 = roof::BOARD + ROOF.x;
fn ease_in(x: f32) -> f32 {
    x * x * (3.0 - 2.0 * x)
}
fn turn_of(a: f32) -> f32 {
    turn(0.0, a)
}

impl Home {
    /// What my partner's phone says about the vehicles.
    fn hear_ride(&mut self, r: &mut Rd) {
        let b = r.u8();
        // A last byte beyond the vehicle has the third bits of both numbers.
        let high = if matches!(r.0.len(), 2 | 16 | 19) { r.0[r.0.len() - 1] } else { 0 };
        let was = (self.foe.ride, self.foe.role);
        let n = b & 3 | (high & 1) << 2;
        (self.foe.ride, self.foe.role) = (if n as usize > RIDES { 0 } else { n }, b >> 2 & 1);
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
        let n = (h & 3 | (high >> 1 & 1) << 2) as usize;
        if n == 0 || n > RIDES || r.0.len() < 14 {
            return;
        }
        let i = n - 1;
        let (seq, coin) = (r.u8(), r.u8());
        let n = |x: u8, k: f32| x as i8 as f32 / 100.0 * k;
        let mut t = Ride {
            p: v(r.f(400.0), DECK, r.f(400.0)), yaw: r.f(4.0), v: v(r.f(60.0), 0.0, r.f(60.0)), wheel: n(r.u8(), 1.0), r: n(r.u8(), 3.3), seq,
            brake: h & 4 != 0, hand: h & 8 != 0, gas: (h >> 4 & 3) as f32 / 3.0, slip: (h >> 6) as f32 / 3.0, ..Ride::default()
        };
        if i == HELI {
            (t.p.y, t.v.y) = (r.f(HIGHEST), n(r.u8(), 12.0));
        }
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
                    let side = dir(r.yaw + PI / 2.0) * ((k % 2) as f32 * 1.8 - 0.9) * if is_bike(i) { 0.1 } else { 1.0 };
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
    pub fn at(look: Pet, zone: u8) -> Home {
        let clock = now();
        let (wind, rain) = weather(clock);
        let world = World::build();
        let p = world.start[zone.min(3) as usize];
        let mut h = Home {
            world, me: Body { p, yaw: 0.0, look, ..Default::default() }, foe: Body::default(), foe_to: p, foe_yaw: 0.0, foe_age: 99.0,
            vel: V3::default(), spin: 0.0, yaw: -0.12, pitch: 0.16, dist: 6.0, zoom: 1.0, pinch: 0.0, snd: 0, eye: p + v(0.0, 2.5, 6.0), aim: p, t: 0.0, held: 0, fx: 0, clock, mode: 0, mode_seq: 0,
            hour: hour(0, clock), wind, rain, chase: 0.0, fixed: None,
            foe_old: false, want: 0, want_t: 0.0, foe_want: 0, charge: None, ball: Ball::default(), foe_ball: None, foe_ball_to: None, foe_aim: false, score: 0, foe_score: 0, won: (0, 0.0),
            rockets: Vec::new(), lanterns: Vec::new(), lamps: 0, foe_lamps: None, room: 0, room_seq: 0, eased: [0.0; 3], leap: 0.0, fired: 0, foe_fired: None, pause: 0.0,
            rides: parked(), mine: [false; RIDES], told: [None; RIDES], coin: (clock * 1e4) as u64 as u8, cabs: Vec::new(), inside: false, gaze: (0.0, 0.0), look: 0.0, cuddle: false, cuddle_seq: 0, honk: 0.0, foe_honk: false,
            marks: Vec::new(), kid: Kid::default(), alone: 0.0, ended: [V3::default(); RIDES * 2], view: Cell::new([0.0; 16]),
        };
        h.traffic();
        h
    }
    fn traffic(&mut self) {
        self.cabs = drive::cabs(&self.world);
        for c in &mut self.cabs {
            c.step(&self.world, self.clock, 0.0, &[]);
        }
    }
    pub fn here(&self) -> bool {
        self.foe_age < GONE && !self.foe_old
    }
    /// Which part of the world I am in: 0 by the sea, 1 on the roof, 2 in the city.
    pub fn zone(&self) -> u8 {
        zone(self.me.p)
    }
    /// Where food comes from here: 1 the café's menu, 2 a shelf in the shop, 3 a fridge.
    fn menu(&self) -> u8 {
        let by = |all: &[V3], r: f32| all.iter().any(|p| (*p - self.me.p).flat() < r && (p.y - self.me.p.y).abs() < 1.0);
        if self.me.seat > 0 {
            self.world.date.contains(&(self.me.seat as usize - 1)) as u8
        } else if by(&self.world.shelves, 1.5) {
            2
        } else if by(&self.world.fridges, 1.3) {
            3
        } else {
            0
        }
    }
    fn together(&self) -> bool {
        self.here() && (self.foe.p - self.me.p).len() < 3.4
    }
    /// The dish I can eat from: its number, and how much is left of it.
    fn plate(&self) -> Option<(u8, f32)> {
        let (id, share) = if self.me.food > 0 { (self.me.food, self.me.share) } else if self.foe.share && self.together() { (self.foe.food, true) } else { (0, false) };
        let eaten = self.me.bites as u32 + if share && self.together() { self.foe.bites as u32 } else { 0 };
        (id > 0 && eaten < shops::BITES as u32).then(|| (id, 1.0 - eaten as f32 / shops::BITES as f32))
    }
    /// What is heard when the lights, the curtains or the door change.
    fn switched(&mut self, was: u8) {
        if matches!(self.zone(), 0 | 3) {
            for (i, s) in [snd::SWITCH, snd::CURTAIN, snd::DOOR].into_iter().enumerate() {
                if (was ^ self.room) >> i & 1 == 1 {
                    self.snd |= s;
                }
            }
        }
    }
    /// The lift I stand in.
    fn lift(&self) -> Option<usize> {
        self.world.lifts.iter().position(|l| (l.x - self.me.p.x).abs() < 1.5 && (self.me.p.z - l.z).abs() < 1.9 && (self.me.p.y - l.y).abs() < 1.0)
    }
    /// To another floor of the same building: 0 to 4 in our tower, 5 and 6 in the tower you jump from.
    fn ride_lift(&mut self, to: usize) {
        let Some(at) = self.lift() else { return };
        let Some(l) = self.world.lifts.get(to).copied() else { return };
        if (at < 5) != (to < 5) || at == to {
            return;
        }
        let d = l - self.world.lifts[at];
        (self.me.p, self.aim, self.eye) = (self.me.p + d, self.aim + d, self.eye + d);
        self.vel = V3::default();
        self.me.yaw = 0.0;
        self.yaw = 0.0;
        self.snd |= snd::DING;
    }
    /// The three lamps nearest to me, fading in and out as they change.
    pub fn lamps(&self) -> [[f32; 4]; 3] {
        let p = self.me.p;
        let mut all: Vec<(f32, [f32; 4])> = self.world.lamps[self.zone() as usize].iter().map(|l| (v(l[0] - p.x, (l[1] - 2.0 - p.y) * 3.0, l[2] - p.z).len(), *l)).collect();
        all.sort_by(|a, b| a.0.total_cmp(&b.0));
        let next = all.get(3).map_or(f32::MAX, |l| l.0);
        core::array::from_fn(|i| {
            let Some((d, mut l)) = all.get(i).copied() else { return [0.0, -999.0, 0.0, 0.0] };
            if next < f32::MAX {
                l[3] *= ((next - d) / 2.5).clamp(0.0, 1.0);
            }
            l
        })
    }
    /// How bright the lamps of the place I am in are.
    pub fn lit(&self) -> f32 {
        if matches!(self.zone(), 0 | 3) { 1.0 - self.eased[0] } else { 1.0 }
    }
    /// At once to the other end of the world, next to my partner if they are there.
    fn go(&mut self, to: u8) {
        if to > 3 {
            return;
        }
        if self.me.ride > 0 {
            self.get_out();
        }
        let mut p = self.world.start[to as usize];
        if self.here() && (self.foe.p - p).flat() < 0.8 {
            p.x += 1.1;
        }
        self.me = Body { p, look: self.me.look, ..Default::default() };
        (self.vel, self.spin, self.chase, self.charge, self.want) = (V3::default(), 0.0, 0.0, None, 0);
        (self.yaw, self.pitch, self.dist, self.aim, self.eye) = (-0.12, 0.16, 6.0, p, p + v(0.0, 2.5, 6.0));
        self.snd |= snd::DOOR;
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
            2 if self.kid_tapped(a, b) => {
                self.take_kid();
                return 2;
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
                self.hour = hour(self.mode, self.clock);
                self.mode_seq = self.mode_seq.wrapping_add(1);
            }
            7 | 8 => {
                self.me.seat = 0;
                self.me.p = origin(self.zone()) + v(a, if op == 7 { DECK + 0.3 } else { UPPER + 0.3 }, b);
                self.me.p.y = self.floor(self.me.p).0;
            }
            9 => {
                self.fixed = Some((a.clamp(0.0, 1.0), b.clamp(0.0, 1.0)));
                (self.wind, self.rain) = (a.clamp(0.0, 1.0), b.clamp(0.0, 1.0));
            }
            10 => self.go(a.clamp(0.0, 3.0) as u8),
            // Play game number a together, or stop asking with -1.
            11 => {
                self.want = (a as i32 + 1).clamp(0, 8) as u8;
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
                let fire = if self.zone() == 1 { 1.0 - (self.me.p - FIRE).len() / 8.0 } else { 0.0 };
                return n(self.rain) | n(self.sky().night) << 4 | n(fire) << 8 | (self.zone() as i32) << 12;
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
                for i in 0..RIDES as u8 {
                    let on = self.me.ride == i + 1 || self.here() && self.foe.ride == i + 1;
                    let near = if self.me.ride == i + 1 { 1.0 } else { 1.0 - (self.rides[i as usize].p - self.me.p).len() / 40.0 };
                    if on && near > best.0 {
                        best = (near, i + 1);
                    }
                }
                let Some(r) = self.rides.get((best.1 as usize).wrapping_sub(1)) else { return 0 };
                if best.1 as usize == HELI + 1 {
                    return ((r.gas * 48.0 + (r.v.len() / 24.0).min(1.0) * 15.0) as i32).min(63) | 3 << 10 | ((best.0 * 15.0) as i32) << 12;
                }
                let (v, gear) = (r.speed(), 9.5);
                // Four gears, heard as the note climbing and falling back.
                let k = ((v / gear).fract() * 0.55 + (v / 42.0).min(1.0) * 0.45) * (v / 3.0).min(1.0);
                let n = |f: f32, m: f32| (f.clamp(0.0, 1.0) * m) as i32;
                return n(k * 0.75 + r.gas * 0.25, 63.0) | n(r.slip, 15.0) << 6 | (if best.1 as usize == HELI + 1 { 3 } else { (best.1 as i32 + 1) % 2 + 1 }) << 10 | n(best.0, 15.0) << 12;
            }
            // For tests: stand the car at a, b, along the highway if that is where it is.
            22 => {
                let p = v(a, DECK, b);
                let (s, out, _) = self.world.beside(p);
                let yaw = if out.abs() < 14.0 { heading(self.world.along(s + 2.0).1) } else { self.rides[0].yaw };
                self.rides[0] = Ride { p, yaw, seq: self.rides[0].seq, ..Ride::default() };
                self.mine[0] = true;
                self.board(0, 0);
            }
            // For tests: sit in vehicle a, where it stands.
            23 if (0.0..RIDES as f32).contains(&a) => self.board(a as usize, 0),
            // Take dish a from the menu, the shelf or the fridge, for both of us with b = 1.
            27 if self.menu() > 0 && (1.0..16.0).contains(&a) => {
                (self.me.food, self.me.share, self.me.bites) = (a as u8, b == 1.0, 0);
                self.fx |= FX_TAP;
                self.snd |= snd::SIT;
            }
            // A bite, from my plate or from the one we share.
            28 if self.plate().is_some() && self.me.chew <= 0.15 => {
                self.me.bites += 1;
                self.me.chew = 0.9;
                self.fx |= FX_TAP;
                self.snd |= snd::BITE;
            }
            // Put it away, or share it.
            29 if a == 1.0 => self.me.share = !self.me.share,
            29 => (self.me.food, self.me.bites, self.me.share) = (0, 0, false),
            // Our little one: with a = 1 it lives here (b = 1: since this moment), 0 not. Returns whether it is here (1) and with me (2).
            31 => {
                if a >= 0.0 {
                    self.kid.mine = a == 1.0;
                    if b == 1.0 {
                        self.kid.party = 7.0;
                        self.kid.place(self.me.p + dir(self.me.yaw) * 0.8);
                        self.snd |= snd::SCORE | snd::HUG;
                        self.fx |= FX_GOOD;
                    }
                }
                return self.kid.here() as i32 | (self.kid_mine() as i32) << 1;
            }
            // Where its name belongs on the screen: x and y from -1000 to 1000 in 16 bits each, or 0.
            32 => {
                let far = (self.kid.p - self.eye).len() > 30.0;
                let Some((x, y, _)) = self.screen(self.kid.p + v(0.0, 1.35, 0.0)).filter(|q| self.kid.here() && !far && q.0.abs() < 1.1 && q.1.abs() < 1.1) else { return 0 };
                return ((x * 1000.0) as i32 + 2000) << 16 | ((y * 1000.0) as i32 + 2000);
            }
            33 if self.kid.here() => self.take_kid(),
            // Am I under the roof of one of our homes?
            34 => {
                let p = self.me.p - SEASIDE;
                return (self.zone() == 3 || self.zone() == 0 && mansion::covered(p.x, p.z)) as i32;
            }
            // How high over the ground I am, in metres.
            30 => return (self.me.p.y - heli::under(&self.world, self.me.p)).max(0.0) as i32,
            // For tests: stand at height a.
            26 => self.me.p.y = self.floor(v(self.me.p.x, a + 0.3, self.me.p.z)).0,
            24 if a >= 0.0 => self.ride_lift(a as usize),
            // Lights, curtains and the door, by their bit. With b = 1 all of them for the night, with 2 all for the morning.
            25 => {
                let was = self.room;
                self.room = if b == 1.0 { 7 } else if b == 2.0 { 0 } else { self.room ^ (a as u8 & 7) };
                self.room_seq = self.room_seq.wrapping_add(1);
                self.fx |= FX_TAP;
                self.switched(was);
            }
            _ => {}
        }
        self.mode as i32
    }
    /// It is with me. Alone it always is.
    fn kid_mine(&self) -> bool {
        self.kid.with_me || !self.here()
    }
    fn kid_tapped(&self, a: f32, b: f32) -> bool {
        self.kid.here() && self.screen(self.kid.p + v(0.0, 0.45, 0.0)).is_some_and(|(x, y, w)| {
            let r = (1.3 / w).clamp(0.07, 0.4);
            (a - x).abs() < r * 1.3 && (b - y).abs() < r
        })
    }
    /// It comes to me, and waves.
    fn take_kid(&mut self) {
        if !self.kid.with_me {
            (self.kid.with_me, self.kid.seq) = (true, (self.kid.seq + 1) & 15);
        }
        self.kid.wave = 1.8;
        self.fx |= FX_TAP;
        self.snd |= snd::BUNNY | snd::KITTEN;
    }
    /// What whoever it is with does, seen from its height.
    fn lead(&self) -> Lead {
        let b = if self.kid_mine() { &self.me } else { &self.foe };
        if b.ride > 0 {
            let i = b.ride as usize - 1;
            let r = &self.rides[i];
            let q = if i == HELI { v(0.0, 0.94, 0.80) } else if is_bike(i) { v(0.0, 1.00, -0.20) } else { v(0.0, 0.94, 1.45) };
            return Lead::Hold(r.tf(is_bike(i)).then(&Tf::new(q, 0.0, 0.0, 0.0)));
        }
        let (p, yaw, lean, _) = self.pose_of(b);
        if self.in_bed(b) {
            // Between the two pillows.
            let s = b.seat as usize - 1;
            let mid = self.world.seats.iter().enumerate().find(|(i, q)| *i != s && q.rest == Rest::Bed && (q.p - p).len() < 2.0).map_or(p + dir(yaw + PI / 2.0) * 0.5, |(_, q)| (p + q.p) * 0.5);
            return Lead::Lie(Tf::new(mid + v(0.0, 0.05, 0.0) - dir(yaw) * 0.1, yaw, lean, 0.0), self.eased[0] > 0.5);
        }
        if b.seat > 0 {
            return Lead::Hold(Tf::new(p, yaw, lean, 0.0).then(&Tf::new(v(0.0, 0.16, -0.52), 0.0, 0.0, 0.0)));
        }
        if b.chute || b.air && p.y - self.floor(p).0 > 2.5 {
            return Lead::Hold(Tf::new(p, yaw, 0.0, 0.0).then(&Tf::new(v(0.0, 0.55, -0.62), PI, 0.0, 0.0)));
        }
        Lead::Walk { p, yaw, swim: b.swim, air: b.air }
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
        let q = p - SEASIDE;
        let house = under_house(q.x, q.z, 0.0);
        let mut y = if house { -1.15 } else { self.world.open(p) };
        let mut soft = !house && !self.world.paved(p);
        for b in self.world.near(p) {
            if p.x > b.a.x - 0.12 && p.x < b.b.x + 0.12 && p.z > b.a.z - 0.12 && p.z < b.b.z + 0.12 && b.b.y <= p.y + STEP_UP && b.b.y > y {
                y = b.b.y;
                soft = false;
            }
        }
        (y, soft)
    }
    fn push_out(&self, p: &mut V3) {
        for _ in 0..2 {
            let at = *p;
            for b in self.world.near(at) {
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
        if self.eased[2] > 0.5 {
            // The closed bedroom door.
            for a in DOORS {
                let b = a + v(1.6, 2.6, 0.0);
                if p.y > a.y - 1.0 && p.y < b.y && p.x > a.x - WIDE && p.x < b.x + WIDE && (p.z - a.z).abs() < WIDE + 0.06 {
                    p.z = a.z + (WIDE + 0.06) * if self.me.p.z < a.z { -1.0 } else { 1.0 };
                }
            }
        }
        if zone(*p) == 1 {
            // The garden, and behind its wall the whole width of the tower.
            if self.leap <= 0.0 {
                let [x0, x1, z0, _] = roof::EDGE;
                let (a, b) = if p.z < ROOF.z + 10.0 { (x0 + ROOF.x, x1 + ROOF.x) } else { (12.7, 43.3) };
                (p.x, p.z) = (p.x.clamp(a, b), p.z.clamp(z0 + ROOF.z, 44.4));
            }
        } else if p.y < PEAK + 4.0 {
            if let Some((n, deep)) = self.world.keep(*p, 0.5, true) {
                // High up under a parachute the wind carries you back, just in time for the landing.
                let left = (p.y - 1.5) / 3.6;
                *p = *p + n * if self.me.air && left > 0.1 { (deep * STEP / left).min(deep) } else { deep };
            }
        }
        for (i, r) in self.rides.iter().enumerate() {
            if (r.p.y - p.y).abs() > 1.6 {
                continue;
            }
            let (c, size) = if i == HELI { ([r.p - dir(r.yaw) * 0.6, r.p + dir(r.yaw) * 0.6], heli::ROUND - 0.5) } else { r.round(is_bike(i)) };
            for q in c {
                let d = v(p.x - q.x, 0.0, p.z - q.z);
                let l = d.flat();
                if l < size + 0.15 && l > 1e-3 {
                    *p = *p + d * ((size + 0.15 - l) / l);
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
        let mut best = (2.5f32, None);
        for (i, r) in self.rides.iter().enumerate() {
            if (r.p.y - self.me.p.y).abs() > 1.5 || self.me.air {
                continue;
            }
            let l = (r.p - self.me.p).flat() - if i == HELI { 0.9 } else { 0.0 };
            let driven = self.here() && self.foe.ride == i as u8 + 1 && self.foe.role == 0;
            if l < best.0 && r.speed() < 4.0 {
                best = (l, Some((i, driven)));
            }
        }
        best.1
    }
    fn lost(&self) -> bool {
        self.me.p.y < DECK + 1.0 && self.world.paved(self.me.p) && self.me.ride == 0 && self.me.seat == 0 && self.rides[..HELI].iter().all(|r| (r.p - self.me.p).flat() > 24.0)
    }
    /// A car nobody sits in comes to me, onto the nearest free spot in front.
    fn call(&mut self) {
        let Some(i) = (0..HELI).find(|i| !is_bike(*i) && !(self.here() && self.foe.ride as usize == i + 1)) else { return };
        let mut r = Ride { p: self.me.p + dir(self.yaw) * 4.0, yaw: self.yaw + PI / 2.0, seq: self.rides[i].seq.wrapping_add(1), ..Ride::default() };
        r.p.y = DECK;
        for _ in 0..12 {
            r.collide(&self.world, &[(self.me.p, 1.2, V3::default())], false);
            (r.v, r.r) = (V3::default(), 0.0);
        }
        self.rides[i] = r;
        (self.mine[i], self.told[i]) = (true, None);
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
        if i == HELI && r.p.y - heli::under(&self.world, r.p) > 1.0 {
            // Out of the open side. The parachute opens by itself if there is far to fall.
            self.me.p = r.p + right * (side * 2.1) + v(0.0, 0.6, 0.0);
            self.vel = r.v * 0.6 + right * (side * 3.0);
            (self.me.air, self.me.yaw, self.leap) = (true, r.yaw, 0.0);
            self.yaw = r.yaw.rem_euclid(TAU);
            self.fx |= FX_GOOD;
            self.snd |= snd::JUMP;
            return;
        }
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
        self.me.p = v(best.1.x, if i == HELI { r.p.y } else { DECK }, best.1.z);
        self.me.yaw = r.yaw;
        self.yaw = r.yaw.rem_euclid(TAU);
        self.vel = V3::default();
        self.snd |= snd::DOOR;
        self.fx |= FX_TAP;
    }
    /// Everything on wheels, once a step.
    fn roll(&mut self, dt: f32, x: f32, y: f32, buttons: u8) {
        self.honk -= dt;
        self.look -= dt;
        let here = self.here();
        for i in 0..RIDES {
            let bike = is_bike(i);
            let (mine, driving) = (self.mine[i], self.me.ride == i as u8 + 1 && self.me.role == 0);
            if mine && i == HELI {
                let mut r = self.rides[i];
                let hard = heli::step(&mut r, &self.world, dt, if driving { x } else { 0.0 }, if driving { y } else { 0.0 }, if driving { buttons } else { 0 }, driving);
                if hard > 2.0 {
                    self.snd |= snd::CRASH;
                    self.fx |= FX_HIT;
                }
                // Left alone somewhere, it goes back to the helipad.
                let near = |b: &Body| b.ride as usize == HELI + 1 || (b.p - r.p).len() < 35.0;
                self.alone = if near(&self.me) || here && near(&self.foe) || r.gas > 0.0 { 0.0 } else { self.alone + dt };
                if self.alone > 25.0 || !r.p.x.is_finite() || !r.p.y.is_finite() || !r.yaw.is_finite() || !r.v.x.is_finite() {
                    r = Ride { seq: r.seq.wrapping_add(1), ..parked()[i] };
                    self.alone = 0.0;
                }
                self.rides[i] = r;
            } else if mine {
                let mut r = self.rides[i];
                if driving || r.speed() > 0.05 {
                    let soft = !self.world.paved(r.p);
                    // One button is enough for a wheelie.
                    let gas = if bike && buttons & drive::HAND != 0 { drive::GAS } else { 0 };
                    let (x, b) = if driving { (x, buttons | gas) } else { (0.0, drive::HAND) };
                    r.step(dt, x, b, bike, soft);
                    let mut round: Vec<(V3, f32, V3)> = self.cabs.iter().filter(|c| (c.p - r.p).flat() < 9.0).flat_map(|c| c.round()).collect();
                    for (k, o) in self.rides.iter().enumerate().filter(|(k, o)| *k != i && (o.p - r.p).len() < 9.0) {
                        let (c, size) = o.round(is_bike(k));
                        round.extend(c.map(|c| (c, size, o.v)));
                    }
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
                (r.r, r.wheel, r.gas, r.slip) = (lerp(r.r, t.r, k), lerp(r.wheel, t.wheel, k), lerp(r.gas, t.gas, k), lerp(r.slip, t.slip, k));
                (r.brake, r.hand) = (t.brake, t.hand);
                let push = (r.forward() - was) / dt;
                if i == HELI {
                    heli::dress(r, dt, dir(r.yaw) * push);
                } else {
                    r.dress(dt, push, bike);
                }
            }
            if i == HELI {
                continue;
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
        let mut way: Vec<(V3, f32, V3)> = Vec::with_capacity(RIDES * 2 + 2);
        for (i, r) in self.rides.iter().enumerate().filter(|(_, r)| r.p.y < DECK + 3.0) {
            let (c, size) = r.round(is_bike(i));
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
        let t = if i == HELI { heli::seat(r, b.role) } else { drive::seat(r, is_bike(i), b.role) };
        if is_bike(i) || b.hug <= 0.0 || !self.cuddling() {
            return Some(t);
        }
        let k = (b.hug / (HUG * 0.5)).min(1.0);
        Some(t.then(&if b.role == 0 { Tf::new(v(0.10 * k, 0.0, 0.0), 0.10 * k, 0.0, -0.13 * k) } else { Tf::new(v(-0.26 * k, 0.0, 0.0), -0.30 * k, 0.0, 0.26 * k) }))
    }
    fn in_bed(&self, b: &Body) -> bool {
        b.seat > 0 && self.world.seats.get(b.seat as usize - 1).is_some_and(|s| s.rest == Rest::Bed)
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
        let mut p = s.p + dir(s.yaw) * match s.rest {
            Rest::Chair => 0.85,
            Rest::Bed => 0.9,
            Rest::Swing(_) => 1.1,
        };
        // Up first, then down onto whatever is there.
        p.y = s.p.y + 0.1;
        self.me.seat = 0;
        self.push_out(&mut p);
        p.y = p.y.max(self.floor(p).0);
        self.me.p = p;
        self.vel = V3::default();
    }
    /// 0 jump, 1 sit, 2 swing, 3 stand up, 4 throw the ball, 5 fireworks, 6.. play an arcade game, 11 drive, 12 ride along, 13 get out, 14 and 15 in a lift, 16 jump off, 17 lie down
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
        if let Some(l) = self.lift() {
            return if l < 5 { 14 } else { 15 };
        }
        if LEAPS.iter().any(|l| (*l - self.me.p).flat() < 1.5 && (l.y - self.me.p.y).abs() < 1.0) {
            return 16;
        }
        match self.free_seat() {
            Some(i) if self.world.seats[i].rest == Rest::Bed => 17,
            Some(i) if self.world.seats[i].rest == Rest::Chair => 1,
            Some(_) => 2,
            None if self.zone() == 1 => {
                let near = |p: V3, r: f32| (p - self.me.p).flat() < r;
                if let Some(i) = (0..roof::MACHINES.len()).find(|i| near(up(roof::front(*i)), 0.82)) {
                    if i < 5 { 6 + i as u8 } else { 13 + i as u8 }
                } else if near(ROCKETS, 1.7) {
                    5
                } else if near(up(roof::LANTERNS), 1.6) {
                    21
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
        let ([x0, x1, z0, z1], p) = (roof::COURT, self.me.p - ROOF);
        self.zone() == 1 && p.x > x0 && p.x < x1 && p.z > z0 && p.z < z1
    }
    /// A paper lantern leaves somebody's hands.
    fn let_go(&mut self, p: V3, yaw: f32, n: u8) {
        if self.lanterns.len() >= 16 {
            self.lanterns.remove(0);
        }
        self.lanterns.push((p + dir(yaw) * 0.6 + v(0.0, 1.5, 0.0), 0.0, n));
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
        self.ball = Ball { p: from, v: v(d.x / l * a.cos() * s, a.sin() * s, d.z / l * a.cos() * s), t: 0.001, worth: if l > roof::FAR - 0.1 { 3 } else { 2 } };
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
            let q = b.p - (HOOP + d * (roof::RING / l));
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
        if b.worth > 0 && was >= HOOP.y && b.p.y < HOOP.y && l < roof::RING {
            self.score = (self.score + b.worth).min(31);
            b.worth = 0;
            b.v = v(b.v.x * 0.25, b.v.y * 0.6, b.v.z * 0.25);
            self.snd |= snd::SCORE;
            self.fx |= FX_GOOD;
        }
        let b = &mut self.ball;
        let floor = TOP + DECK + BALL;
        if b.p.y < floor && b.v.y < 0.0 {
            if b.v.y < -1.0 {
                self.snd |= snd::BOUNCE;
            }
            b.p.y = floor;
            b.v = v(b.v.x * 0.8, -b.v.y * 0.62, b.v.z * 0.8);
        }
        for (p, s, lo, hi) in [(&mut b.p.x, &mut b.v.x, ROOF.x - 12.7, ROOF.x + 12.7), (&mut b.p.z, &mut b.v.z, ROOF.z - 9.7, ROOF.z + 9.6)] {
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
        let (r, bike) = (self.rides[i], is_bike(i));
        if self.inside {
            if self.look <= 0.0 {
                let k = ease(3.5, dt);
                self.gaze = (self.gaze.0 * (1.0 - k), self.gaze.1 * (1.0 - k));
            }
            let t = if i == HELI { heli::seat(&r, self.me.role) } else { drive::seat(&r, bike, self.me.role) };
            self.eye = t.at(if bike { v(0.0, 0.96, -0.10) } else { v(0.0, 1.02, 0.14) });
            let (yaw, pitch) = (r.yaw + self.gaze.0, self.gaze.1 - 0.15);
            self.aim = self.eye + (dir(yaw) * pitch.cos() + v(0.0, pitch.sin(), 0.0)) * 5.0 - v(0.0, 0.55, 0.0);
            self.yaw = r.yaw.rem_euclid(TAU);
            return;
        }
        if self.look <= 0.0 {
            let slide = if r.forward() > 4.0 { turn(r.yaw, heading(r.v)).clamp(-0.9, 0.9) * 0.45 } else { 0.0 };
            self.yaw = (self.yaw + turn(self.yaw, r.yaw + slide) * ease(4.2, dt)).rem_euclid(TAU);
            self.pitch = lerp(self.pitch, if i == HELI { 0.26 } else { 0.20 }, ease(2.5, dt));
        }
        let aim = r.p + v(0.0, if i == HELI { 1.9 } else { 1.35 }, 0.0);
        // Stuck to the car along the road, soft up and down.
        self.aim = if (self.aim - aim).len() > 6.0 { aim } else { v(aim.x, lerp(self.aim.y, aim.y, ease(10.0, dt)), aim.z) };
        let back = -(dir(self.yaw) * self.pitch.cos()) + v(0.0, self.pitch.max(-0.1).sin(), 0.0);
        let low = if i == HELI { self.world.open(r.p).max(SEA) } else { DECK } + 0.25;
        let full = (if i == HELI { 11.0 } else if bike { 5.0 } else { 6.2 } + r.speed() * 0.045) * self.zoom;
        let mut room = full;
        for k in 1..=24 {
            let d = full * k as f32 / 24.0;
            let q = self.aim + back * d;
            let hit = self.world.near(q).any(|b| b.b.x - b.a.x + b.b.z - b.a.z > 0.9 && q.x > b.a.x - 0.2 && q.x < b.b.x + 0.2 && q.y > b.a.y - 0.2 && q.y < b.b.y + 0.2 && q.z > b.a.z - 0.2 && q.z < b.b.z + 0.2);
            if hit || q.y < low {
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
        // The city lights the edge of the night sky.
        horizon = mix(horizon, rgb(0x6A3F5C), night * 0.62);
        zenith = mix(zenith, rgb(0x14163A), night * 0.5);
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
        for (i, top) in self.world.swings.iter().copied().enumerate() {
            if (top - self.eye).len() > 70.0 {
                continue;
            }
            let a = self.swing_of(i);
            let seat = top + v(0.0, -a.cos() * SWING_LEN, -a.sin() * SWING_LEN);
            let t = Tf::new(seat, 0.0, a, 0.0);
            m.cube(&t, v(-0.42, -0.07, -0.19), v(0.42, 0.0, 0.19), rgb(0xA8714C));
            for x in [-0.36, 0.36] {
                m.rod(&Tf::ID, top + v(x, 0.0, 0.0), t.at(v(x, -0.03, 0.0)), 0.022, 0.022, 5, rgb(0xE9D3AE));
            }
        }
        let from = m.v.len();
        // My own character hides when the camera has no room behind it.
        if (self.eye - (self.me.p + v(0.0, 0.9, 0.0))).len() > 1.75 || self.me.seat > 0 && (self.eye - self.me.p).len() > 1.0 {
            self.pet(m, &self.me, self.pose_of(&self.me), false);
        }
        if self.here() && (self.eye - (self.foe.p + v(0.0, 0.9, 0.0))).len() > 1.1 {
            self.pet(m, &self.foe, self.pose_of(&self.foe), self.foe.look.skin == self.me.look.skin);
        }
        for (p, age, n) in &self.lanterns {
            let s = (age * 2.5).min(1.0);
            let c = [rgb(0xFFB36B), rgb(0xFFD08A), rgb(0xFF9C8A), rgb(0xFFC2D0)][*n as usize % 4];
            let t = Tf::new(*p, self.t * 0.2 + *n as f32, (self.t * 0.9 + *n as f32).sin() * 0.06, 0.0);
            m.glow = 0.42;
            m.rod(&t, v(0.0, -0.28 * s, 0.0), v(0.0, 0.22 * s, 0.0), 0.20 * s, 0.31 * s, 10, c);
            m.egg(&t, v(0.0, 0.22 * s, 0.0), v(0.31, 0.10, 0.31) * s, 9, 0.0, c);
            m.glow = 1.0;
            m.egg(&t, v(0.0, -0.27 * s, 0.0), v(0.09, 0.07, 0.09) * s, 6, 0.0, rgb(0xFFF0C0));
            m.glow = 0.0;
        }
        if self.kid.here() && (self.kid.p - self.eye).len() > 0.9 {
            self.kid.draw(m, self.t);
        }
        self.soft_things(m);
        drive::lamplight(m, from, self.world.lamplit(self.me.p));
        for (i, r) in self.rides.iter().enumerate() {
            let n = i as u8 + 1;
            let on = self.me.ride == n || self.here() && self.foe.ride == n;
            if i == HELI {
                if (r.p - self.eye).len() < 420.0 {
                    heli::draw(m, r, on);
                }
            } else if (r.p - self.eye).len() < 170.0 {
                let from = m.v.len();
                if is_bike(i) { drive::bike(m, r, on, drive::PAINT[i]) } else { drive::car(m, r, on, drive::PAINT[i]) }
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
        if self.zone() == 1 {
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
    /// Parachutes, blankets, curtains and the bedroom door.
    fn soft_things(&self, m: &mut Mesh) {
        let all = [Some(&self.me), self.here().then_some(&self.foe)];
        for (n, b) in all.into_iter().flatten().enumerate() {
            if b.chute {
                let t = Tf::new(b.p, b.yaw, (self.t * 1.3 + n as f32).sin() * 0.05, (self.t * 0.9 + n as f32 * 2.0).sin() * 0.07);
                let rim = |i: usize, k: f32| {
                    let (s, c) = (i as f32 / 12.0 * TAU).sin_cos();
                    let (sk, ck) = (k * PI * 0.5).sin_cos();
                    t.at(v(c * ck * 2.5, 3.2 + sk * 1.35 - if k == 0.0 && i % 2 == 1 { 0.12 } else { 0.0 }, s * ck * 1.9))
                };
                let cols = if n == 0 { [rgb(0xE2506E), rgb(0xFFF1EC)] } else { [rgb(0x7FA8F0), rgb(0xFFF1EC)] };
                for i in 0..12 {
                    for j in 0..5 {
                        let (a, b) = (j as f32 / 5.0, (j + 1) as f32 / 5.0);
                        let q = [rim(i, a), rim(i + 1, a), rim(i + 1, b), rim(i, b)];
                        m.quad(q[0], q[1], q[2], q[3], (q[0] + q[2] - t.at(v(0.0, 2.9, 0.0)) * 2.0).norm(), cols[i / 2 % 2]);
                    }
                    if i % 2 == 0 {
                        m.rod(&Tf::ID, rim(i, 0.0), t.at(v(if i < 3 || i > 9 { 0.38 } else { -0.38 }, 1.15, 0.0)), 0.012, 0.012, 3, rgb(0xF4EFEA));
                    }
                }
            }
            if b.food > 0 && b.ride == 0 && !b.swim {
                let left = 1.0 - (b.bites as f32 + if b.share && self.together() { (if n == 0 { self.foe.bites } else { self.me.bites }) as f32 } else { 0.0 }) / shops::BITES as f32;
                let seat = (b.seat as usize).wrapping_sub(1);
                let t = if self.world.tables.contains(&seat) {
                    let s = &self.world.seats[seat];
                    // On the table in front of me, or in the middle for both.
                    Tf::new(s.p + dir(s.yaw) * if b.share && self.world.date.contains(&seat) { 1.25 } else { 0.78 } + v(0.0, if s.p.y.fract() == 0.0 { 0.3 } else { 0.325 }, 0.0), s.yaw, 0.0, 0.0)
                } else {
                    let (p, yaw, _, sit) = self.pose_of(b);
                    Tf::new(p + dir(yaw) * 0.55 + v(0.0, if sit { 0.42 } else { 0.55 }, 0.0), yaw, 0.0, 0.0)
                };
                shops::food(m, &t.scaled(1.25), b.food, left.clamp(0.0, 1.0));
            }
            if self.in_bed(b) {
                let s = &self.world.seats[b.seat as usize - 1];
                let t = Tf::new(s.p, s.yaw, 0.0, 0.0);
                let breath = (self.t * 1.5 + n as f32).sin() * 0.015;
                m.egg(&t, v(0.0, 0.06, 0.28), v(0.66, 0.44 + breath, 0.72), 16, 0.0, rgb(0xE88AA2));
                m.egg(&t, v(0.0, 0.10, 0.84), v(0.60, 0.40 + breath, 0.13), 12, 0.0, rgb(0xFFF6F0));
            }
        }
        let sea = self.zone() == 0;
        let hinge = DOORS[sea as usize];
        if (self.eye - hinge).len() > 45.0 || !sea && zone(self.eye) != 3 {
            return;
        }
        let t = Tf::new(hinge, (1.0 - ease_in(self.eased[2])) * 1.5, 0.0, 0.0);
        m.cube(&t, v(0.02, 0.0, -0.04), v(1.58, 2.68, 0.04), rgb(0xFBF2EA));
        for (y0, y1) in [(0.25, 1.15), (1.4, 2.45)] {
            m.cube(&t, v(0.25, y0, -0.055), v(1.35, y1, 0.055), rgb(0xEAD3CF));
        }
        m.egg(&t, v(1.42, 1.25, 0.0), v(0.05, 0.05, 0.11), 7, 0.0, rgb(0xD9AE62));
        // Curtains on both windows of the bedroom. They open to the sides.
        let k = lerp(0.14, 0.5, ease_in(self.eased[1]));
        let (y0, y1) = (hinge.y + 0.05, hinge.y + if sea { 2.85 } else { 4.05 });
        let o = v(SEASIDE.x, 0.0, SEASIDE.z);
        let windows = if sea { [(o + v(-4.3, 0.0, -8.7), o + v(-4.3, 0.0, -0.4)), (o + v(-10.0, 0.0, -8.75), o + v(-4.3, 0.0, -8.75))] } else { [(v(12.45, 0.0, 13.45), v(25.3, 0.0, 13.45)), (v(12.45, 0.0, 23.9), v(12.45, 0.0, 13.45))] };
        for (a, b) in windows {
            let along = b - a;
            let out = v(-along.z, 0.0, along.x).norm();
            m.rod(&Tf::ID, a + v(0.0, y1 + 0.03, 0.0), b + v(0.0, y1 + 0.03, 0.0), 0.035, 0.035, 6, rgb(0xD9AE62));
            for side in 0..2 {
                let at = |i: usize| {
                    let f = i as f32 / 26.0 * k;
                    a + along * if side == 0 { f } else { 1.0 - f } + out * (0.05 + 0.09 * (i as f32 * PI * 0.5).sin())
                };
                for i in 0..26 {
                    let (p, q) = (at(i), at(i + 1));
                    let d = (q - p).norm();
                    let n = v(-d.z, 0.0, d.x);
                    m.quad(p + v(0.0, y0, 0.0), q + v(0.0, y0, 0.0), q + v(0.0, y1, 0.0), p + v(0.0, y1, 0.0), if n.dot(out) > 0.0 { n } else { -n }, if i % 2 == 0 { rgb(0xC9627C) } else { rgb(0xB2506A) });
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
            Rest::Bed => (s.p, s.yaw, s.lean, false),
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
        let hold = if b.seat > 0 && self.world.seats.get(b.seat as usize - 1).is_some_and(|s| matches!(s.rest, Rest::Swing(_))) { 1.0 } else { 0.0 };
        let hold = if b.chute { 1.0 } else { hold };
        let bed = self.in_bed(b);
        if bed {
            // Asleep once the lights are out.
            q.eyes = lerp(q.eyes, 0.06, self.eased[0]);
        }
        for (i, k) in [-1.0f32, 1.0].into_iter().enumerate() {
            let wave = if i == 1 { b.wave.clamp(0.0, 1.0) } else { 0.0 };
            let swing = s * k * 0.55 * run + if b.swim { (self.t * 3.0 + k).sin() * 0.5 } else { 0.0 };
            q.arm[i] = (swing - hug * 1.45 - hold * 0.5 - b.aim * 2.5, 0.30 + wave * (2.1 + (self.t * 11.0).sin() * 0.28) + hold * 1.9 - hug * 0.25);
            q.leg[i] = ((c * k).max(0.0) * 0.14 * run + if b.air { 0.05 } else { 0.0 }, s * k * 0.24 * run);
        }
        if riding.is_none() && (b.food > 0 || b.chew > 0.0) && !bed {
            let bite = (b.chew / 0.9 * PI).sin().max(0.0);
            let table = self.world.tables.contains(&(b.seat as usize).wrapping_sub(1));
            let carry = if table || b.food == 0 { -0.25 } else { -1.05 };
            q.arm[0] = (carry, 0.16);
            q.arm[1] = (carry - bite * 1.3, 0.16);
            if b.chew > 0.0 {
                q.eyes = lerp(q.eyes, 0.25, (self.t * 9.0).sin() * 0.5 + 0.5);
            }
        }
        if riding.is_some() {
            let r = &self.rides[b.ride as usize - 1];
            // Ears in the wind, paws on the wheel, or round the one in front.
            q.ears = -(r.speed() / 30.0).min(1.0) * 0.5 + (self.t * 13.0).sin() * 0.05 * (r.speed() / 20.0).min(1.0);
            q.eyes = if b.hug > 0.6 && b.role == 1 { 0.1 } else { Pose::rest(self.t, b.look.skin).eyes };
            for (i, k) in [-1.0f32, 1.0].into_iter().enumerate() {
                let wave = if i == 1 { b.wave.clamp(0.0, 1.0) } else { 0.0 };
                q.arm[i] = match (b.ride, b.role) {
                    (_, 0) => (-1.28 - r.wheel * k * 0.28, 0.10 + wave * 2.1),
                    (n, _) if is_bike(n as usize - 1) => (-1.35, 0.25 + wave * 2.0),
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
        let (at, o) = (self.zone(), SEASIDE);
        let n = if at > 0 { 0 } else { 26 + (self.wind * 40.0) as usize };
        for i in 0..n {
            let f = i as f32;
            let life = 9.0;
            let t = (self.t * (0.75 + (f * 0.37).sin().abs() * 0.4) + f * 1.37) % life;
            let s = v(8.0 + (f * 2.71).sin().abs() * 8.5, 7.6 + (f * 1.3).sin() * 1.2, 11.8 + (f * 3.77).cos().abs() * 6.4);
            let q = s + wd * (t * speed) + v((t * 2.2 + f).sin() * 0.5, -t * 0.85, (t * 1.7 + f * 2.0).cos() * 0.4);
            if q.y < ground(q.x, q.z) + 0.03 {
                continue;
            }
            let q = q + o;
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
        if at != 1 {
            self.road(m, right, up);
        }
        if (self.rides[HELI].p - self.eye).len() < 300.0 {
            heli::blur(m, &self.rides[HELI], &self.world, self.sky().night);
        }
        let s = self.world.beside(self.me.p);
        let under = self.world.near(self.me.p).any(|b| !b.glass && b.a.y > self.me.p.y + 1.6 && b.b.x - b.a.x > 3.0 && self.me.p.x > b.a.x && self.me.p.x < b.b.x && self.me.p.z > b.a.z && self.me.p.z < b.b.z);
        let dry = at == 2 && under || at == 2 && s.1.abs() < 14.0 && s.0 > super::city::TUNNEL[0] && s.0 < super::city::TUNNEL[1];
        if self.rain > 0.05 && !dry {
            for i in 0..260 {
                let f = i as f32;
                let (x, z) = ((f * 12.9898).sin() * 43758.547, (f * 78.233).sin() * 24634.63);
                let (x, z) = (self.eye.x + (x - x.floor() - 0.5) * 26.0, self.eye.z + (z - z.floor() - 0.5) * 26.0);
                let y = 11.0 - (self.t * 13.0 + f * 0.731) % 12.0 + self.me.p.y.max(0.0);
                let q = v(x, y, z) - o;
                if super::mansion::covered(q.x, q.z) && y < 7.2 {
                    continue;
                }
                let p = v(x, y, z);
                // Dry inside the penthouse, wet on its terraces.
                if at == 3 && self.world.near(p).any(|b| !b.glass && b.b.y > y && b.b.x - b.a.x > 3.0 && b.b.z - b.a.z > 3.0 && x > b.a.x && x < b.b.x && z > b.a.z && z < b.b.z) {
                    continue;
                }
                let q = p + v(0.07, 0.55, 0.04);
                let a = self.rain * 0.34;
                m.flat([p - right * 0.008, p + right * 0.008, q], rgb(0xDDEBFA), [a, a, 0.0]);
            }
        }
        // Fireflies near the tree on a dry night.
        let night = self.sky().night * (1.0 - self.rain);
        for c in self.world.fountains.iter().filter(|c| at == 2 && (**c - self.eye).len() < 60.0) {
            for i in 0..90 {
                // From the top bowl up and over, and from the middle one down.
                let (k, high) = (((self.t * 0.9 + i as f32 * 0.137).fract()), i % 3 == 0);
                let a = i as f32 * 2.399;
                let (r0, r1, h0, rise) = if high { (0.05, 0.6, 2.45, 1.0) } else if i % 3 == 1 { (0.75, 1.25, 2.4, 0.06) } else { (1.5, 2.2, 1.5, 0.08) };
                let p = |k: f32| {
                    let down = if high { rise * 4.0 * k * (1.0 - k) - k * 0.05 } else { rise * k - k * k * (h0 - 0.4) };
                    *c + v(a.cos() * lerp(r0, r1, k), h0 + down, a.sin() * lerp(r0, r1, k))
                };
                let (q, w) = (p(k), p((k + 0.05).min(1.0)));
                let s = right * 0.02;
                m.flat([q - s, q + s, w], rgb(0xCFEFFF), [0.55, 0.55, 0.1]);
            }
        }
        if at == 2 {
            // The lamps and the cars are light enough.
        } else if at == 1 {
            self.flames(m, right, up);
            self.sparks(m, right, up);
        } else if night > 0.5 {
            for i in 0..22 {
                let f = i as f32;
                let p = o + v(11.0 + (self.t * 0.21 + f * 1.9).sin() * 7.0, 1.2 + (self.t * 0.5 + f).sin() * 0.7, 12.0 + (self.t * 0.17 + f * 2.7).cos() * 6.0);
                self.glow(m, p, 0.16, rgb(0xFFE38A), night * (0.5 + 0.5 * (self.t * 2.0 + f * 3.0).sin()), right, up);
            }
        }
        if self.kid.here() && self.kid.party > 0.0 {
            for i in 0..14 {
                let f = i as f32;
                let t = (self.t * 0.55 + f * 0.37).fract();
                let p = self.kid.p + v((f * 2.4).cos() * (0.5 + t), 0.6 + t * 2.4, (f * 2.4).sin() * (0.5 + t));
                self.heart(m, p, 0.10 + 0.05 * (f * 1.7).sin().abs(), [rgb(0xFF6F91), rgb(0xFFC9A0), rgb(0xFFD86A)][i % 3], (1.0 - t).min(t * 6.0), right, up);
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
                    let y = if b.p.z - o.z > -9.5 { POOL_Y } else { SEA } + 0.05;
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
        for (p, age, n) in &self.lanterns {
            let k = (age * 2.0).min(1.0) * ((55.0 - age) / 6.0).clamp(0.0, 1.0);
            let c = [rgb(0xFFB36B), rgb(0xFFD08A), rgb(0xFF9C8A), rgb(0xFFC2D0)][*n as usize % 4];
            self.glow(m, *p + v(0.0, 0.1, 0.0), 1.3, c, 0.40 * k * (0.9 + 0.1 * (self.t * 7.0 + *n as f32).sin()), right, up);
        }
        m.sway = 1.0;
        for k in &self.rockets {
            let mut r = Rng::new(k.seed.wrapping_mul(7919));
            r.next();
            let top = ROOF + v(r.range(-24.0, 24.0), r.range(9.0, 17.0), r.range(-56.0, -42.0));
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
        let goal = hour(self.mode, self.clock);
        let gap = (goal - self.hour + 0.5).rem_euclid(1.0) - 0.5;
        self.hour = (self.hour + gap * ease(0.9, dt)).rem_euclid(1.0);
        let (w, r) = self.fixed.unwrap_or_else(|| weather(self.clock));
        self.wind = lerp(self.wind, w, ease(0.25, dt));
        self.rain = lerp(self.rain, r, ease(0.3, dt));

        for (i, e) in self.eased.iter_mut().enumerate() {
            *e = (*e + if self.room >> i & 1 == 1 { dt } else { -dt } * [3.0, 0.7, 2.2][i]).clamp(0.0, 1.0);
        }
        self.me.chew = (self.me.chew - dt).max(0.0);
        self.foe.chew = (self.foe.chew - dt).max(0.0);
        // An empty plate goes away by itself, and so does the count when nothing is left to eat from.
        if self.me.chew <= 0.0 && self.me.bites > 0 && self.plate().is_none() {
            let mine = self.me.food > 0;
            if mine || !(self.foe.share && self.foe.food > 0) {
                (self.me.food, self.me.bites, self.me.share) = (0, 0, false);
            }
            if mine {
                self.fx |= FX_GOOD;
            }
        }
        let press = inp.buttons & !self.held;
        self.held = inp.buttons;
        let pull = (inp.x * inp.x + inp.y * inp.y).sqrt().min(1.0);
        self.me.hug = (self.me.hug - dt).max(0.0);
        self.me.wave = (self.me.wave - dt).max(0.0);
        // A push on the stick ends a hug, but not the first moment of it.
        if pull > 0.3 && self.me.hug > 0.0 && self.me.hug < HUG - 0.7 {
            self.me.hug = 0.0;
        }

        self.roll(dt, inp.x, inp.y, inp.buttons);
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
        let t = self.t;
        for (p, age, n) in &mut self.lanterns {
            *age += dt;
            let k = *n as f32 * 1.7;
            *p = *p + v((t * 0.31 + k).sin() * 0.22 + 0.12, (0.25 + *age * 0.16).min(1.15), -0.35 - (t * 0.23 + k).cos() * 0.18) * dt;
        }
        self.lanterns.retain(|l| l.1 < 55.0);
        self.want_t -= dt;
        if self.want_t <= 0.0 || pull > 0.5 && !matches!(act, 6..=20) {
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
                16 => {
                    // Our roof faces the street on the west, the tower the one on the north.
                    let way = if self.me.p.y > TOP + 10.0 { 0.0 } else { -PI / 2.0 };
                    self.vel = dir(way) * 7.0 + v(0.0, 6.5, 0.0);
                    (self.leap, self.me.air, self.me.yaw) = (2.5, true, way);
                    self.yaw = way.rem_euclid(TAU);
                    self.fx |= FX_GOOD;
                    self.snd |= snd::JUMP;
                }
                1 | 2 | 17 => {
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
                21 => {
                    self.lamps = self.lamps.wrapping_add(1);
                    self.let_go(self.me.p, self.me.yaw, self.lamps);
                    self.fx |= FX_GOOD;
                    self.snd |= snd::SCORE;
                }
                6..=10 | 18..=20 => {
                    self.want = if act < 11 { act - 5 } else { act - 12 };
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
            self.leap = (self.leap - dt).max(0.0);
            if self.me.chute {
                // Forward dives, back slows down, and it always glides a little.
                let (f, r) = (dir(self.yaw), dir(self.yaw + PI / 2.0));
                want = f * (4.6 + inp.y * 3.4) + r * (inp.x * 4.6);
            } else if self.leap > 0.0 {
                want = v(self.vel.x, 0.0, self.vel.z);
            }
            let k = ease(if self.me.chute { 1.6 } else if self.me.air { 4.0 } else { 13.0 }, dt);
            self.vel.x += (want.x - self.vel.x) * k;
            self.vel.z += (want.z - self.vel.z) * k;
            self.vel.y += GRAV * dt;
            if self.me.chute {
                let fall = -3.3 - inp.y.max(0.0) * 1.9;
                self.vel.y = self.vel.y.max(lerp(self.vel.y, fall, ease(5.0, dt)));
            }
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
            if self.vel.y > 0.0 && self.world.near(p).any(|b| p.x > b.a.x && p.x < b.b.x && p.z > b.a.z && p.z < b.b.z && b.a.y > before + 0.8 && b.a.y < p.y + TALL) {
                p.y = before;
                self.vel.y = 0.0;
            }
            let (mut y, _) = self.floor(v(p.x, before, p.z));
            let [x0, x1, z0, z1] = POOL;
            let q = p - SEASIDE;
            let pool = q.x > x0 && q.x < x1 && q.z > z0 && q.z < z1;
            let water = if zone(p) > 0 { -99.0 } else if pool { POOL_Y } else if q.z < -9.0 || q.x.abs() > 20.0 { SEA } else { -99.0 };
            // Deep enough to float: the water holds you with your shoulders out.
            let dry = !self.me.swim;
            self.me.swim = y < water - 0.75 && p.y < water + 0.1;
            if dry && self.me.swim {
                self.snd |= snd::SPLASH;
            }
            if self.me.swim || y < water - 0.75 {
                y = water - 0.18;
            }
            // It opens by itself when there is far to fall.
            if self.me.air && !self.me.chute && self.vel.y < -7.0 && p.y - y > 7.0 {
                self.me.chute = true;
                self.fx |= FX_GOOD;
                self.snd |= snd::CHUTE;
            }
            let b = p - ROOF - roof::BOUNCE;
            if p.y <= y && self.me.air && self.vel.y < -3.0 && b.flat() < roof::BOUNCE_R && b.y.abs() < 0.6 {
                // The trampoline throws you higher every time.
                self.vel.y = (-self.vel.y * 0.92 + 3.0).min(13.0);
                p.y = y + 0.02;
                self.fx |= FX_LAND;
                self.snd |= snd::JUMP;
            } else if p.y <= y || !self.me.air && self.vel.y <= 0.0 && p.y - y < STEP_UP {
                if self.me.air && self.vel.y < -4.0 {
                    self.fx |= FX_LAND;
                }
                // Steps are climbed smoothly instead of in jumps.
                p.y = if p.y < y { lerp(p.y, y, ease(18.0, dt)).max(y - STEP_UP) } else { lerp(p.y, y, ease(18.0, dt)) };
                self.vel.y = 0.0;
                self.me.air = false;
                self.me.chute = false;
                self.leap = 0.0;
            } else {
                self.me.air = true;
            }
            if !p.x.is_finite() || p.y < -8.0 {
                p = self.world.start[self.zone() as usize];
                self.vel = V3::default();
            }
            self.me.p = p;
            self.me.speed = sp;
            let was = self.me.step;
            self.me.step += sp * dt * 2.9;
            if (was / PI) as u32 != (self.me.step / PI) as u32 && sp > 0.6 && !self.me.air && !self.me.swim {
                let wood = match self.zone() {
                    0 => true,
                    1 => self.me.p.z < ROOF.z,
                    3 => self.me.p.y > LEVELS[1] - 0.5 || self.me.p.z < 13.0,
                    _ => false,
                };
                self.snd |= if self.floor(self.me.p).1 { snd::GRASS } else if wood { snd::WOOD } else { snd::STONE };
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
        let gap = self.foe.p.y - self.floor(self.foe.p).0;
        self.foe.chute = self.foe.air && self.foe.ride == 0 && gap > if self.foe.chute { 0.8 } else { 6.5 };

        if self.kid.here() {
            let lead = self.lead();
            if self.kid.p == V3::default() {
                self.kid.place(self.me.p);
            }
            if self.hearts() && self.kid.party <= 0.0 {
                self.kid.party = 0.3;
            }
            self.kid.step(dt, self.t, lead);
        }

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
        let full = if self.me.chute { 9.5 } else if sit { 5.2 } else { 6.0 } * self.zoom;
        let mut room = full;
        for i in 1..=40 {
            let d = full * i as f32 / 40.0;
            let q = self.aim + back * d;
            let hit = self.world.near(q).any(|b| {
                !b.glass && b.b.x - b.a.x + b.b.z - b.a.z > 0.9 && q.x > b.a.x - 0.2 && q.x < b.b.x + 0.2 && q.y > b.a.y - 0.2 && q.y < b.b.y + 0.2 && q.z > b.a.z - 0.2 && q.z < b.b.z + 0.2
            });
            let l = q - SEASIDE;
            let low = if under_house(l.x, l.z, 0.0) { DECK - 0.3 } else { self.world.open(q).max(SEA) } + 0.2;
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
        let big = FARTHEST;
        w.f(m.p.x, big);
        w.f(m.p.y, HIGHEST);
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
        w.u8(JOINED & 1 | self.want << 1 | ball << 4 | ((m.aim > 0.5) as u8) << 6 | JOINED >> 1 << 7);
        w.u8(self.fired);
        w.u8(self.score);
        w.u8(self.room);
        w.u8(self.room_seq);
        w.u8(m.food | (m.share as u8) << 7);
        w.u8(m.bites);
        w.u8(self.kid.mine as u8 | (self.kid.with_me as u8) << 1 | self.kid.seq << 2 | (self.want >> 3) << 6 | (self.lamps & 1) << 7);
        if ball == 2 {
            let p = self.ball.p - ROOF;
            w.f(p.x, 40.0);
            w.f(p.y, 40.0);
            w.f(p.z, 40.0);
        }
        w.u8(m.ride & 3 | m.role << 2 | (self.cuddle as u8) << 3 | self.cuddle_seq << 4 | ((self.honk > 0.0) as u8) << 7);
        // One vehicle at a time: the one I drive nearly always, another I left somewhere now and then.
        let turn = (self.t * 15.0) as u32;
        let mine = (m.ride > 0 && m.role == 0).then(|| m.ride as usize - 1);
        let other = || (0..RIDES).map(|k| (turn as usize / 9 + k) % RIDES).find(|k| self.mine[*k] && Some(*k) != mine);
        let i = match mine {
            Some(i) if turn % 9 != 0 => Some(i),
            _ => other().or(mine),
        };
        // The third bits of both vehicle numbers come last.
        let high = |i: Option<usize>| m.ride >> 2 | (i.map_or(0, |i| i as u8 + 1) >> 2) << 1;
        let Some(i) = i else {
            w.u8(0);
            return w.u8(high(None));
        };
        let r = &self.rides[i];
        w.u8((i as u8 + 1) & 3 | (r.brake as u8) << 2 | (r.hand as u8) << 3 | (((r.gas * 3.0) as u8).min(3)) << 4 | ((r.slip * 3.0) as u8).min(3) << 6);
        w.u8(r.seq);
        w.u8(self.coin);
        w.f(r.p.x, big);
        w.f(r.p.z, big);
        w.f(turn_of(r.yaw), 4.0);
        w.f(r.v.x, 60.0);
        w.f(r.v.z, 60.0);
        w.u8((r.wheel * 100.0) as i8 as u8);
        w.u8((r.r / 3.3 * 100.0) as i8 as u8);
        if i == HELI {
            w.f(r.p.y, HIGHEST);
            w.u8((r.v.y / 12.0 * 100.0) as i8 as u8);
        }
        w.u8(high(Some(i)));
    }
    fn unpack(&mut self, r: &mut Rd) {
        if r.0.len() < 14 {
            return;
        }
        // Older apps have three separate places. We cannot meet there.
        let more = r.0.get(18).copied().unwrap_or(0);
        let was_here = self.here();
        let together = more & 1 | more >> 7 << 1 == JOINED;
        self.foe_old = !together;
        let big = FARTHEST;
        let fresh = together && !was_here;
        self.foe_to = v(r.f(big), r.f(HIGHEST), r.f(big));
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
            let (room, seq) = (r.u8() & 7, r.u8());
            let ahead = seq.wrapping_sub(self.room_seq);
            if (1..128).contains(&ahead) || ahead == 0 && room > self.room {
                let was = self.room;
                (self.room, self.room_seq) = (room, seq);
                self.switched(was);
            }
            let (food, bites) = (r.u8(), r.u8());
            if bites > self.foe.bites {
                self.foe.chew = 0.9;
                self.snd |= if self.together() { snd::BITE } else { 0 };
            }
            (self.foe.food, self.foe.share, self.foe.bites) = (food & 15, food & 128 != 0, bites);
            let k = r.u8();
            self.kid.theirs = k & 1 != 0;
            let (with_them, seq) = (k & 2 != 0, k >> 2 & 15);
            self.foe_want |= (k >> 6 & 1) << 3;
            if self.foe_lamps.is_some_and(|l| l != k >> 7) {
                let n = self.lanterns.len() as u8 + 7;
                self.let_go(self.foe_to, self.foe.yaw, n);
            }
            self.foe_lamps = Some(k >> 7);
            let ahead = seq.wrapping_sub(self.kid.seq) & 15;
            // Both or neither of us holding its hand: whoever stands further west lets go, or takes it.
            let clash = ahead == 0 && with_them == self.kid.with_me && self.kid.here() && self.me.p.x < self.foe_to.x;
            if (1..8).contains(&ahead) || clash {
                (self.kid.with_me, self.kid.seq) = (!with_them, seq);
            }
            self.foe_aim = more >> 6 & 1 != 0;
            self.foe_ball_to = (more >> 4 & 3 == 2).then(|| v(r.f(40.0), r.f(40.0), r.f(40.0)) + ROOF);
            self.foe_ball = (more >> 4 & 3 != 0).then(|| self.foe_ball.unwrap_or_else(|| self.hands(&self.foe)));
            if self.foe_fired.is_some_and(|n| n != fired) {
                self.launch(fired);
            }
        } else {
            self.foe.seat = 0;
            self.foe_ball = None;
            self.foe.ride = 0;
            self.foe.food = 0;
            self.kid.theirs = false;
            self.foe_lamps = None;
        }
        if together {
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
    /// bits. b: partner here, close enough to hug, (no longer used), on an old app, 4 bits strength of the throw (0 = none),
    /// 5 bits my points, 5 bits theirs, on the court, 2 bits who won. 2 bits who won, whether we share a
    /// vehicle, 2 bits my partner's place. c: 2 bits sky, 2 bits the place, 3 bits the game I ask for, 3 bits theirs, 2 bits my vehicle, riding along, seen from
    /// the seat, 8 bits km/h, cuddling, and whether the car is too far away.
    fn hud(&self) -> Hud {
        let s = if self.here() { self.screen(self.pose_of(&self.foe).0 + v(0.0, if self.foe.look.skin == 0 { 2.0 } else { 1.75 }, 0.0)) } else { None };
        let d = (self.foe.p - self.me.p).len();
        let away = self.foe_age < GONE && !self.here();
        let power = self.charge.map_or(0, |c| 1 + (bar(c) * 14.0) as u32);
        let bits = self.here() as u32 | ((self.here() && d < 7.0) as u32) << 1 | (away as u32) << 2 | ((self.foe_age < GONE && self.foe_old) as u32) << 3
            | power << 4 | (self.score as u32) << 8 | (if self.here() { self.foe_score as u32 } else { 0 }) << 13 | (self.on_court() as u32) << 18 | (self.won.0 as u32) << 19 | (self.beside_me() as u32) << 21 | (zone(self.foe.p) as u32) << 22;
        let fast = if self.me.ride > 0 { (self.rides[self.me.ride as usize - 1].speed() * 3.6) as u32 } else { 0 };
        let c = self.mode as u32 | (self.zone() as u32) << 2 | (self.want as u32 & 7) << 4 | (if self.here() { self.foe_want as u32 & 7 } else { 0 }) << 7
            | (if self.me.ride == 0 { 0 } else if self.me.ride as usize == HELI + 1 { 3 } else { is_bike(self.me.ride as usize - 1) as u32 + 1 }) << 10 | (self.me.role as u32) << 12 | (self.inside as u32) << 13 | fast.min(255) << 14 | (self.cuddling() as u32) << 22 | (self.lost() as u32) << 23;
        Hud { mine: s.map_or(9.0, |q| q.0), theirs: s.map_or(9.0, |q| q.1), a: (self.action() as u32 | self.lift().map_or(15, |l| l as u32) << 5 | (self.room as u32) << 9 | (self.me.chute as u32) << 12 | (self.in_bed(&self.me) as u32) << 13 | (self.menu() as u32) << 14 | (self.me.food as u32) << 16 | (self.me.share as u32) << 20 | (self.plate().is_some() as u32) << 21 | (self.want as u32 >> 3) << 22 | (if self.here() { self.foe_want as u32 >> 3 } else { 0 }) << 23) as f32, b: bits as f32, c: c as f32 }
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
            assert!(h.me.p.x.is_finite() && h.eye.x.is_finite() && h.me.p.y > -3.0 && h.me.p.y < PEAK + 12.0);
        }
    }
    fn tell(a: &Home, b: &mut Home) {
        let mut q = Vec::new();
        a.pack(&mut Wr(&mut q));
        assert!(q.len() <= 52, "{}", q.len());
        b.unpack(&mut Rd(&q));
    }
    /// Walks straight towards a place in this zone, like a thumb on the stick would.
    fn go(h: &mut Home, x: f32, z: f32) {
        let o = origin(h.zone());
        let (x, z) = (x + o.x, z + o.z);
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
        // In at the front door, round the courtyard, up the stairs, along the gallery and out onto the balcony.
        for (x, z) in [(-2.4, 3.0), (-6.5, 3.0), (-6.5, 7.2), (-11.0, 7.2), (-12.6, 11.4), (-12.9, 13.5), (-19.9, 13.5)] {
            go(&mut h, x, z);
        }
        assert!((h.me.p.y - UPPER).abs() < 0.1, "upstairs is {}", h.me.p.y);
        for (x, z) in [(-19.9, 11.6), (-16.5, 10.8), (-16.0, 7.0), (-8.0, 7.0), (-8.0, 9.5), (-8.0, 7.0)] {
            go(&mut h, x, z);
        }
        for (x, z) in [(-8.0, 1.0), (-8.0, -2.0), (-7.0, -4.0), (-2.4, -4.0), (-2.4, 3.0)] {
            go(&mut h, x, z);
        }
        assert!((h.me.p.y - UPPER).abs() < 0.1);
        // The rail holds.
        h.yaw = PI / 2.0;
        run(&mut h, 2.0, Input { x: 0.0, y: 1.0, buttons: 0 });
        assert!(h.me.p.x < SEASIDE.x - 1.0 && (h.me.p.y - UPPER).abs() < 0.1);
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
    /// In from the street, through the lobby into the lift, and over to the garage.
    #[test]
    fn the_tower_can_be_walked() {
        let mut h = Home::at(Pet::default(), 2);
        run(&mut h, 0.5, Input::default());
        for (x, z) in [(18.0, 15.0), (18.0, 38.0), (18.0, 42.0), (18.0, 38.0), (18.0, 30.0), (20.5, 25.0), (25.3, 25.0), (25.3, 18.0), (29.2, 10.0)] {
            go(&mut h, x, z);
            assert!((h.me.p.y - DECK).abs() < 0.1, "{:?}", h.me.p);
        }
    }
    /// To the café's table, order one dish for both, and eat it up together.
    #[test]
    fn a_dinner_for_two() {
        let (mut a, mut b) = (Home::at(Pet::default(), 2), Home::at(Pet::default(), 2));
        for (h, k) in [(&mut a, 0), (&mut b, 1)] {
            go(h, 18.5, -13.0);
            h.me.p = h.world.seats[h.world.date[k]].p;
            h.me.seat = h.world.date[k] as u8 + 1;
            assert_eq!(h.menu(), 1);
        }
        both(&mut a, &mut b, 0.5, Input::default(), Input::default());
        a.ask(27, 2.0, 1.0);
        both(&mut a, &mut b, 0.3, Input::default(), Input::default());
        assert!(b.plate().is_some_and(|p| p.0 == 2 && p.1 == 1.0));
        for _ in 0..3 {
            a.ask(28, 0.0, 0.0);
            both(&mut a, &mut b, 1.0, Input::default(), Input::default());
            b.ask(28, 0.0, 0.0);
            both(&mut a, &mut b, 1.0, Input::default(), Input::default());
        }
        both(&mut a, &mut b, 1.0, Input::default(), Input::default());
        for h in [&a, &b] {
            assert!(h.plate().is_none() && h.me.food == 0 && h.me.bites == 0, "{} {}", h.me.food, h.me.bites);
        }
        // The shop's shelves and the fridges can be reached.
        let p = [a.world.shelves.clone(), a.world.fridges.clone()].concat();
        for q in p {
            a.me.seat = 0;
            a.me.p = q;
            run(&mut a, 0.4, Input::default());
            assert!(a.menu() > 1, "{q:?} {:?}", a.me.p);
        }
    }
    /// Every floor of both lifts, and down from both edges on a parachute.
    #[test]
    fn lifts_and_parachutes() {
        for (zone, from, to) in [(3, 1, 4), (2, 0, 1)] {
            let mut h = Home::at(Pet::default(), zone);
            h.me.p = h.world.lifts[from];
            h.ask(24, 6.0, 0.0);
            assert_eq!(h.lift(), Some(from));
            for k in [2, 3, 0, to] {
                h.ask(24, k as f32, 0.0);
                run(&mut h, 0.3, Input::default());
                assert_eq!(h.lift(), Some(k));
                assert!((h.me.p.y - h.world.lifts[k].y).abs() < 0.1);
            }
        }
        for (i, l) in LEAPS.into_iter().enumerate() {
            let mut h = Home::at(Pet::default(), 2);
            h.me.p = l;
            run(&mut h, 0.3, Input::default());
            assert_eq!(h.action(), 16, "{i} {:?}", h.me.p);
            h.step(STEP, Input { buttons: BTN_A, ..Input::default() });
            run(&mut h, 3.0, Input::default());
            assert!(h.me.chute, "{i} {:?}", h.me.p);
            run(&mut h, 45.0, Input::default());
            assert!(!h.me.chute && !h.me.air && h.me.p.y < 70.0, "{i} {:?}", h.me.p);
        }
    }
    /// Up the stairs, into the bedroom, to bed; and the closed door keeps us in.
    #[test]
    fn the_penthouse_can_be_lived_in() {
        let mut h = Home::at(Pet::default(), 3);
        run(&mut h, 0.3, Input::default());
        assert_eq!(h.zone(), 3);
        for (x, z, y) in [(23.5, 42.3, 0), (23.5, 32.6, 1), (17.8, 33.5, 1)] {
            go(&mut h, x, z);
            println!("{x} {z}: {:?}", h.me.p);
            assert!((h.me.p.y - LEVELS[y]).abs() < 0.2, "{x} {z} {:?}", h.me.p);
        }
        h.me.p = v(17.8, LEVELS[1], 26.0);
        go(&mut h, 17.8, 22.0);
        h.ask(25, 0.0, 1.0);
        run(&mut h, 2.0, Input::default());
        h.yaw = PI;
        run(&mut h, 1.5, Input { y: 1.0, ..Input::default() });
        assert!(h.me.p.z < 24.0 && h.lit() == 0.0, "{:?}", h.me.p);
        go(&mut h, 19.6, 21.6);
        assert_eq!(h.action(), 17, "{:?}", h.me.p);
        h.step(STEP, Input { buttons: BTN_A, ..Input::default() });
        run(&mut h, 1.0, Input::default());
        assert!(h.in_bed(&h.me));
        h.ask(25, 0.0, 2.0);
        h.step(STEP, Input { buttons: BTN_A, ..Input::default() });
        run(&mut h, 1.0, Input::default());
        assert!(!h.in_bed(&h.me) && h.me.p.y > LEVELS[1] - 0.1 && h.me.p.y < LEVELS[1] + 1.0, "{:?}", h.me.p);
    }
    /// The car finds its way off the highway to the house, and we get out and walk in.
    #[test]
    fn the_road_to_the_sea() {
        let mut h = Home::at(Pet::default(), 2);
        h.ask(22, LANE[0].x + 3.0, LANE[0].z);
        h.rides[0].yaw = -PI / 2.0;
        for _ in 0..60 * 20 {
            let r = h.rides[0];
            let near = r.p.x < LANE[1].x + 14.0;
            let want = -PI / 2.0 + (r.p.z - LANE[0].z) * 0.05;
            h.step(STEP, Input { x: (turn(r.yaw, want) * 2.0).clamp(-1.0, 1.0), y: 0.0, buttons: if near { drive::HAND } else { drive::GAS } });
        }
        assert!((h.rides[0].p - LANE[1]).flat() < 15.0, "{:?}", h.rides[0].p);
        h.ask(17, 0.0, 0.0);
        run(&mut h, 0.5, Input::default());
        assert_eq!(h.zone(), 0);
        go(&mut h, 15.0, 6.5);
        go(&mut h, 5.0, 4.5);
        assert!((h.me.p.y - DECK).abs() < 0.1, "{:?}", h.me.p);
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
        assert!(w.solid.v.len() / 3 < 300_000);
    }
    #[test]
    fn the_roof_holds() {
        let mut h = Home::at(Pet::default(), 1);
        for k in 0..16 {
            h.yaw = k as f32 * 2.4;
            run(&mut h, 1.5, Input { x: 0.0, y: 1.0, buttons: (k % 2) as u8 });
            assert!(h.me.p.y > TOP + DECK - 0.1 && (h.me.p.x - ROOF.x).abs() < 13.0 && (h.me.p.z - ROOF.z).abs() < 10.0, "{:?}", h.me.p);
        }
        for (i, m) in roof::MACHINES.into_iter().enumerate() {
            let mut h = Home::at(Pet::default(), 1);
            // Round the second row, and into the lane between the two.
            go(&mut h, -5.2, 6.6);
            go(&mut h, m.x, if i < 5 { 7.5 } else { 6.5 });
            assert_eq!(h.action(), if i < 5 { 6 + i as u8 } else { 13 + i as u8 });
        }
    }
    #[test]
    fn a_good_throw_goes_in_from_anywhere() {
        let (mut best, mut n) = (0, 0);
        for i in 0..40 {
            let mut h = Home::at(Pet::default(), 1);
            h.me.p = ROOF + v(4.0 + (i % 8) as f32 * 0.9, DECK, -0.4 + (i / 8) as f32 * 1.8);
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
    /// Both phones drive their own, one of them with a number 2.1.0 does not know.
    #[test]
    fn we_race() {
        for (i, j) in [(0, 2), (1, 3), (2, 1), (3, 0)] {
            let (mut a, mut b) = (Home::at(Pet::default(), 2), Home::at(Pet { skin: 1, ..Pet::default() }, 2));
            a.board(i, 0);
            b.board(j, 0);
            let go = Input { buttons: drive::GAS, ..Input::default() };
            both(&mut a, &mut b, 2.5, go, go);
            assert_eq!((a.foe.ride as usize, b.foe.ride as usize, a.foe.role), (j + 1, i + 1, 0));
            assert!(a.rides[i].speed() > 3.0 || b.rides[j].speed() > 3.0);
            both(&mut a, &mut b, 3.0, Input { buttons: drive::BRAKE, ..go }, Input { buttons: drive::BRAKE, ..go });
            for k in [i, j] {
                assert!((a.rides[k].p - b.rides[k].p).len() < 1.5, "{i} {j}: {k} {:?} {:?}", a.rides[k].p, b.rides[k].p);
            }
        }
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
        for (i, r) in h.rides.iter_mut().enumerate() {
            if i != HELI {
                r.p = v(100.0, DECK, i as f32 * 10.0);
            }
        }
        assert!(h.lost());
        h.ask(20, 0.0, 0.0);
        assert!(!h.lost() && (h.rides[0].p - h.me.p).flat() < 9.0);
    }
    /// Up from the helipad with both of us, over to the sea, down on the lawn, and a jump on the way back.
    #[test]
    fn we_fly_together() {
        let (mut a, mut b) = (Home::at(Pet::default(), 1), Home::at(Pet::default(), 1));
        let pad = a.rides[HELI].p;
        a.me.p = pad + v(-2.0, 0.0, 0.0);
        b.me.p = pad + v(2.0, 0.0, 0.0);
        let both = |a: &mut Home, b: &mut Home, n: usize, i: &dyn Fn(&Home) -> Input| {
            for k in 0..n {
                let q = i(a);
                a.step(STEP, q);
                b.step(STEP, Input::default());
                if k % 4 == 0 {
                    tell(a, b);
                    tell(b, a);
                }
            }
        };
        both(&mut a, &mut b, 30, &|_| Input::default());
        assert_eq!(a.action(), 11, "{:?} {pad:?}", a.me.p);
        a.step(STEP, Input { buttons: BTN_A, ..Input::default() });
        both(&mut a, &mut b, 20, &|_| Input::default());
        assert_eq!((a.me.ride as usize, b.action()), (HELI + 1, 12));
        b.step(STEP, Input { buttons: BTN_A, ..Input::default() });
        both(&mut a, &mut b, 60 * 4, &|_| Input { buttons: drive::GAS, ..Input::default() });
        assert!(a.me.p.y > pad.y + 8.0 && b.beside_me(), "{:?}", a.me.p);
        let to = heli::lawn();
        both(&mut a, &mut b, 60 * 40, &|a| {
            let (r, d) = (a.rides[HELI], to - a.rides[HELI].p);
            let off = turn(r.yaw, heading(d));
            let far = d.flat();
            Input { x: if far > 4.0 { (off * 2.0).clamp(-1.0, 1.0) } else { 0.0 }, y: if off.abs() < 0.4 { (far / 30.0).clamp(0.0, 1.0) } else { 0.0 }, buttons: if far < 6.0 { drive::BRAKE } else { 0 } }
        });
        let (p, q) = (a.rides[HELI], b.rides[HELI]);
        println!("landed at {:?}, {:?} on the other phone", p.p, q.p);
        assert!((p.p - to).flat() < 9.0 && p.v.len() < 0.01 && (p.p - q.p).len() < 0.5);
        assert_eq!(a.zone(), 0);
        both(&mut a, &mut b, 60 * 5, &|_| Input { buttons: drive::GAS, ..Input::default() });
        a.ask(17, 0.0, 0.0);
        let mut chute = false;
        for _ in 0..60 * 25 {
            both(&mut a, &mut b, 1, &|_| Input::default());
            chute |= a.me.chute;
        }
        assert!(chute && !a.me.air && b.me.ride as usize == HELI + 1, "{chute} {:?}", a.me.p);
        // Nobody flies it, so it came down by itself. Then it goes home.
        assert!(a.rides[HELI].v.len() < 0.01);
        b.ask(17, 0.0, 0.0);
        a.ask(10, 2.0, 0.0);
        b.ask(10, 2.0, 0.0);
        both(&mut a, &mut b, 60 * 34, &|_| Input::default());
        assert!((a.rides[HELI].p - pad).len() < 0.2 && (b.rides[HELI].p - pad).len() < 0.5, "{:?} {:?}", a.rides[HELI].p, b.rides[HELI].p);
    }
    /// The trampoline throws higher and higher, and a lantern shows up on both phones.
    #[test]
    fn fun_on_the_roof() {
        let (mut a, mut b) = (Home::at(Pet::default(), 1), Home::at(Pet::default(), 1));
        a.me.p = ROOF + roof::BOUNCE;
        let mut top = 0.0f32;
        for i in 0..400 {
            a.step(STEP, Input { buttons: (i == 30) as u8 * BTN_A, ..Input::default() });
            top = top.max(a.me.p.y - ROOF.y - roof::BOUNCE.y);
        }
        assert!(top > 3.0 && top < 6.0, "{top}");
        a.me.p = ROOF + roof::LANTERNS + v(0.0, 0.0, 1.2);
        (a.vel, a.me.air) = (V3::default(), false);
        both(&mut a, &mut b, 0.5, Input::default(), Input::default());
        assert_eq!(a.action(), 21);
        both(&mut a, &mut b, 0.1, Input { buttons: BTN_A, ..Input::default() }, Input::default());
        both(&mut a, &mut b, 20.0, Input::default(), Input::default());
        assert_eq!((a.lanterns.len(), b.lanterns.len()), (1, 1));
        assert!(a.lanterns[0].0.y > TOP + 12.0);
        a.ask(11, 7.0, 0.0);
        both(&mut a, &mut b, 0.5, Input::default(), Input::default());
        assert_eq!((a.want, b.foe_want), (8, 8));
    }
    /// It follows upstairs, changes hands, sits in the back and sleeps between us.
    #[test]
    fn our_little_one() {
        let (mut a, mut b) = (Home::new(Pet::default()), Home::new(Pet { skin: 1, ..Pet::default() }));
        a.ask(31, 1.0, 1.0);
        let both = |a: &mut Home, b: &mut Home, n: usize| {
            for k in 0..n {
                a.step(STEP, Input::default());
                b.step(STEP, Input::default());
                if k % 4 == 0 {
                    tell(a, b);
                    tell(b, a);
                }
            }
        };
        both(&mut a, &mut b, 60);
        assert!(b.kid.here() && a.kid.with_me != b.kid.with_me);
        a.ask(33, 0.0, 0.0);
        both(&mut a, &mut b, 20);
        assert!(a.kid.with_me && !b.kid.with_me);
        for (x, z) in [(-2.4, 3.0), (-6.5, 3.0), (-6.5, 7.2), (-11.0, 7.2), (-12.6, 11.4), (-12.9, 13.5), (-19.9, 13.5), (-19.9, 11.6)] {
            go(&mut a, x, z);
            tell(&a, &mut b);
            b.step(STEP, Input::default());
        }
        both(&mut a, &mut b, 180);
        assert!((a.kid.p - a.me.p).len() < 2.0 && (a.kid.p.y - UPPER).abs() < 0.2, "{:?} {:?}", a.kid.p, a.me.p);
        assert!((b.kid.p - a.kid.p).len() < 1.5, "{:?} {:?}", a.kid.p, b.kid.p);
        b.ask(33, 0.0, 0.0);
        both(&mut a, &mut b, 120);
        assert!(!a.kid.with_me && b.kid.with_me && (a.kid.p - b.me.p).len() < 2.5);
        b.ask(10, 2.0, 0.0);
        b.ask(23, 0.0, 0.0);
        both(&mut a, &mut b, 120);
        assert!((b.kid.p - b.rides[0].p).len() < 2.2 && b.kid.p.y > 0.9, "{:?}", b.kid.p);
        b.get_out();
        let bed = b.world.seats.iter().position(|s| s.rest == Rest::Bed).unwrap();
        b.me.seat = bed as u8 + 1;
        both(&mut a, &mut b, 90);
        assert!((b.kid.p - b.me.p).len() < 1.2, "{:?} {:?}", b.kid.p, b.me.p);
        let mut m = Mesh::new();
        b.bodies(&mut m);
        assert!(m.v.iter().all(|x| x.p.iter().all(|c| c.is_finite())));
    }
    #[test]
    fn one_world_and_an_old_app() {
        let (mut a, mut b) = (Home::new(Pet::default()), Home::new(Pet::default()));
        // Together wherever each of us is, and close again after a jump.
        tell(&a, &mut b);
        assert!(b.here());
        a.ask(10, 1.0, 0.0);
        tell(&a, &mut b);
        b.step(STEP, Input::default());
        assert!(b.here() && b.hud().b as u32 >> 22 == 1 && b.hud().b as u32 & 2 == 0, "{}", b.hud().b as u32 >> 22);
        b.ask(10, 1.0, 0.0);
        tell(&a, &mut b);
        tell(&b, &mut a);
        a.step(STEP, Input::default());
        assert!(a.here() && b.here() && a.hud().b as u32 & 2 != 0);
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
        assert!(w.solid.v.len() / 3 < 300_000);
    }
}
