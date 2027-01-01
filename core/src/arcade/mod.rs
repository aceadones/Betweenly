//! The arcade games: small live games for two, simulated and drawn here.
//!
//! DATA-FLOW: no network and no disk in this module. [Arcade::pack] gives the few bytes that describe
//! *my own* player, [Arcade::unpack] takes the partner's. The app seals them ([live]) and moves them.
//!
//! Each phone runs its own player and only decides things about itself (was I hit, did I finish), so
//! nothing waits for the other side and a slow connection never freezes a game. Practice mode is a
//! second copy of the game played by the computer, talking through exactly the same packets.
mod draw;
#[cfg(target_os = "android")]
pub mod gl;
#[cfg(target_os = "android")]
pub mod pet_gl;
pub mod city;
pub mod drive;
pub mod heli;
mod home;
mod kid;
#[cfg(target_os = "android")]
mod home_gl;
mod hop;
mod kart;
pub mod live;
mod math;
mod mesh;
mod puck;
mod snow;
mod sumo;
mod tanks;
mod tower;
mod treat;
pub mod pet;
pub mod soft;
mod wire;
mod roof;
mod skyscraper;
mod penthouse;
mod mansion;
pub mod shops;
mod world;

pub use draw::{Draw, Vtx};
use draw::*;
use math::*;
use wire::{Rd, Wr};

pub const BTN_A: u8 = 1;
pub const BTN_B: u8 = 2;
/// Small events the phone turns into a tap of the vibration motor.
pub const FX_TAP: u8 = 1;
pub const FX_LAND: u8 = 2;
pub const FX_GOOD: u8 = 4;
pub const FX_HIT: u8 = 8;

const STEP: f32 = 1.0 / 60.0;
const COUNTDOWN: f32 = 3.0;

#[derive(Clone, Copy, Default, Debug)]
pub struct Input {
    pub x: f32,
    pub y: f32,
    pub buttons: u8,
}
#[derive(Clone, Copy, PartialEq, Debug)]
pub enum Outcome {
    Win = 1,
    Lose = 2,
    Draw = 3,
}
#[derive(Clone, Copy, Default)]
pub struct Hud {
    pub mine: f32,
    pub theirs: f32,
    pub a: f32,
    pub b: f32,
    pub c: f32,
}
pub struct Look {
    pub top: Col,
    pub low: Col,
    pub fog: f32,
}

pub(crate) trait Game: Send {
    fn step(&mut self, dt: f32, inp: Input);
    fn draw(&self, d: &mut Draw);
    /// The parts that never move, built once.
    fn scene(&self, d: &mut Draw);
    /// Eye, target and field of view.
    fn camera(&self, aspect: f32) -> (V3, V3, f32);
    fn look(&self) -> Look;
    fn pack(&self, w: &mut Wr);
    fn unpack(&mut self, r: &mut Rd);
    fn outcome(&self) -> Option<Outcome>;
    fn hud(&self) -> Hud;
    fn fx(&mut self) -> u8;
    /// What the computer would press. `level` runs from 0 (easy) to 1 (hard).
    fn think(&self, level: f32) -> Input;
    fn home(&mut self) -> Option<&mut home::Home> {
        None
    }
    fn place(&self) -> Option<&home::Home> {
        None
    }
    /// Told the camera of every frame, for a game that has to know where things are on the screen.
    fn seen(&self, _m: &[f32; 16]) {}
}

/// The games with a winner. Number 5 is the Hangout, which phones with an older app know by that number.
pub const GAMES: [u8; 8] = [0, 1, 2, 3, 4, 6, 7, 8];
pub const HOME: u8 = 5;
fn make(kind: u8, me: usize, seed: u32) -> Box<dyn Game> {
    match kind {
        0 => Box::new(kart::KartGame::new(me, seed)),
        1 => Box::new(hop::HopGame::new(me, seed)),
        2 => Box::new(snow::SnowGame::new(me, seed)),
        3 => Box::new(tanks::TankGame::new(me, seed)),
        6 => Box::new(sumo::SumoGame::new(me, seed)),
        7 => Box::new(puck::PuckGame::new(me, seed)),
        8 => Box::new(treat::TreatGame::new(me, seed)),
        HOME => Box::new(home::Home::at(pet::Look::default(), 0)),
        _ => Box::new(tower::TowerGame::new(me, seed)),
    }
}

#[derive(Clone, Copy, PartialEq, Debug)]
pub enum Phase {
    /// Waiting for the partner's first packet of this round.
    Wait = 0,
    Count = 1,
    Play = 2,
    Over = 3,
}

pub struct Arcade {
    kind: u8,
    me: usize,
    seed: u32,
    round: u8,
    phase: Phase,
    clock: f32,
    spare: f32,
    game: Box<dyn Game>,
    bot: Option<Box<dyn Game>>,
    level: f32,
    input: Input,
    /// Buttons pressed since the last step, so a quick tap between two frames still counts.
    tapped: u8,
    settle: f32,
    result: Option<Outcome>,
    fx: u8,
    their_round: u8,
    /// Goes up whenever the still scenery must be sent to the graphics chip again.
    pub scene: u32,
}

impl Arcade {
    pub fn new(kind: u8, me: usize, seed: u32, practice: bool, level: f32) -> Arcade {
        let mut a = Arcade {
            kind, me: me & 1, seed, round: 0, phase: Phase::Wait, clock: 0.0, spare: 0.0, game: make(kind, me & 1, seed), bot: None, level: level.clamp(0.0, 1.0),
            input: Input::default(), tapped: 0, settle: 0.0, result: None, fx: 0, their_round: 0, scene: 0,
        };
        if practice {
            a.bot = Some(make(kind, 1 - a.me, seed));
            a.phase = Phase::Count;
        }
        if kind == HOME {
            a.bot = None;
            a.phase = Phase::Play;
        }
        a
    }
    pub fn home(&mut self) -> Option<&mut home::Home> {
        self.game.home()
    }
    pub fn place(&self) -> Option<&home::Home> {
        self.game.place()
    }
    pub fn fov(&self, aspect: f32) -> f32 {
        self.game.camera(aspect).2
    }
    /// The Hangout with my own pet in it, as it is dressed now.
    pub fn hangout(look: pet::Look, place: u8) -> Arcade {
        // Any small game to begin with, so the place is not built twice.
        let mut a = Arcade::new(0, 0, 0, false, 0.0);
        (a.kind, a.phase) = (HOME, Phase::Play);
        a.game = Box::new(home::Home::at(look, place));
        a
    }
    fn round_seed(&self) -> u32 {
        self.seed.wrapping_add((self.round as u32).wrapping_mul(7919))
    }
    /// Another round. With a partner it begins once both have asked.
    pub fn again(&mut self) {
        if self.phase != Phase::Over {
            return;
        }
        self.round = self.round.wrapping_add(1);
        let seed = self.round_seed();
        self.game = make(self.kind, self.me, seed);
        self.scene += 1;
        self.result = None;
        self.clock = 0.0;
        self.settle = 0.0;
        self.phase = Phase::Wait;
        if self.bot.is_some() {
            self.bot = Some(make(self.kind, 1 - self.me, seed));
            self.phase = Phase::Count;
        }
    }
    pub fn input(&mut self, x: f32, y: f32, buttons: u8) {
        let ok = |q: f32| if q.is_finite() { q.clamp(-1.0, 1.0) } else { 0.0 };
        self.tapped |= buttons & !self.input.buttons;
        self.input = Input { x: ok(x), y: ok(y), buttons };
    }
    /// Moves the game on by `dt` seconds of real time, in fixed steps.
    pub fn advance(&mut self, dt: f32) {
        // After a pause the game carries on from where it was instead of racing to catch up.
        self.spare += dt.clamp(0.0, 0.1);
        while self.spare >= STEP {
            self.spare -= STEP;
            self.step();
        }
    }
    fn step(&mut self) {
        match self.phase {
            Phase::Wait => {}
            Phase::Count => {
                self.clock += STEP;
                if self.clock >= COUNTDOWN {
                    self.clock = 0.0;
                    self.phase = Phase::Play;
                    self.fx |= FX_GOOD;
                }
            }
            Phase::Play | Phase::Over => {
                self.clock += STEP;
                let mut inp = self.input;
                inp.buttons |= core::mem::take(&mut self.tapped);
                if self.phase == Phase::Over {
                    inp = Input::default();
                }
                self.game.step(STEP, inp);
                if let Some(bot) = &mut self.bot {
                    let think = bot.think(self.level);
                    bot.step(STEP, think);
                    bot.fx();
                    // The same small packets as a real partner, 15 times a second.
                    if (self.clock * 60.0) as u32 % 4 == 0 {
                        let mut b = Vec::with_capacity(32);
                        bot.pack(&mut Wr(&mut b));
                        self.game.unpack(&mut Rd(&b));
                        b.clear();
                        self.game.pack(&mut Wr(&mut b));
                        bot.unpack(&mut Rd(&b));
                    }
                }
                self.fx |= self.game.fx();
                if self.phase == Phase::Play && self.game.outcome().is_some() {
                    // A moment for a last packet from the other side, so both phones agree on a close finish.
                    self.settle += STEP;
                    if self.settle > 0.8 {
                        self.result = self.game.outcome();
                        self.phase = Phase::Over;
                    }
                }
            }
        }
    }
    pub fn pack(&self) -> Vec<u8> {
        let mut b = Vec::with_capacity(40);
        b.push(self.kind);
        b.push(self.round);
        self.game.pack(&mut Wr(&mut b));
        b
    }
    pub fn unpack(&mut self, b: &[u8]) {
        if b.len() < 3 || b[0] != self.kind || self.bot.is_some() {
            return;
        }
        self.their_round = b[1];
        if b[1] != self.round {
            return;
        }
        if self.phase == Phase::Wait {
            self.phase = Phase::Count;
            self.clock = 0.0;
        }
        self.game.unpack(&mut Rd(&b[2..]));
    }
    /// phase, countdown, mine, theirs, a, b, c, result, vibration, partner wants another round, seconds, round
    pub fn hud(&mut self) -> [f32; 12] {
        let h = self.game.hud();
        let left = if self.phase == Phase::Count { (COUNTDOWN - self.clock).ceil() } else { 0.0 };
        let ask = self.phase == Phase::Over && self.their_round == self.round.wrapping_add(1);
        let fx = core::mem::take(&mut self.fx);
        [
            self.phase as u8 as f32, left, h.mine, h.theirs, h.a, h.b, h.c, self.result.map_or(0.0, |r| r as u8 as f32), fx as f32, ask as u8 as f32, self.clock,
            self.round as f32,
        ]
    }
    pub fn draw(&self, d: &mut Draw) {
        self.game.draw(d);
    }
    pub fn draw_scene(&self, d: &mut Draw) {
        self.game.scene(d);
    }
    pub fn look(&self) -> Look {
        self.game.look()
    }
    pub fn view(&self, aspect: f32) -> [f32; 16] {
        let (mut eye, at, fov) = self.game.camera(aspect);
        if self.phase == Phase::Count {
            // A short swoop in while the countdown runs.
            let k = (1.0 - self.clock / 1.6).max(0.0);
            eye = eye + (eye - at) * (k * k * 0.7);
        }
        let near = if self.kind == HOME { 0.2 } else { 0.4 };
        let m = mul(&perspective(fov, aspect, near, 800.0), &look(eye, at, v(0.0, 1.0, 0.0)));
        self.game.seen(&m);
        m
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn play(kind: u8, seed: u32, a: f32, b: f32, delay: usize) -> (Option<Outcome>, Option<Outcome>, f32) {
        let mut g = [Arcade::new(kind, 0, seed, false, 0.0), Arcade::new(kind, 1, seed, false, 0.0)];
        let mut mail: [std::collections::VecDeque<(usize, Vec<u8>)>; 2] = Default::default();
        let level = [a, b];
        for tick in 0..60 * 400 {
            for i in 0..2 {
                let t = g[i].game.think(level[i]);
                g[i].input(t.x, t.y, t.buttons);
                g[i].advance(STEP + 1e-6);
                if tick % 4 == 0 {
                    let p = g[i].pack();
                    assert!(p.len() <= 40, "packet of game {kind} is {}", p.len());
                    mail[1 - i].push_back((tick + delay, p));
                }
                while mail[i].front().is_some_and(|m| m.0 <= tick) {
                    let m = mail[i].pop_front().unwrap();
                    g[i].unpack(&m.1);
                }
            }
            if g[0].phase == Phase::Over && g[1].phase == Phase::Over {
                return (g[0].result, g[1].result, g[0].clock);
            }
        }
        (g[0].result, g[1].result, -1.0)
    }

    /// Two phones play whole games over a slow link, and both must finish and agree on who won.
    #[test]
    fn every_game_ends_and_both_agree() {
        for kind in GAMES {
            for seed in 1..7 {
                for delay in [3, 12] {
                    let (a, b, t) = play(kind, seed * 977, 0.9, 0.4, delay);
                    println!("game {kind} seed {seed} delay {delay}: {a:?} {b:?} after {t:.0} s");
                    let want = match a.expect("never finished") {
                        Outcome::Win => Outcome::Lose,
                        Outcome::Lose => Outcome::Win,
                        Outcome::Draw => Outcome::Draw,
                    };
                    assert_eq!(b, Some(want), "game {kind} seed {seed}");
                }
            }
        }
    }

    #[test]
    fn junk_packets_are_harmless() {
        let mut r = Rng::new(5);
        for kind in GAMES {
            let mut g = Arcade::new(kind, 0, 3, false, 0.0);
            let mut d = Draw::new();
            for i in 0..3000 {
                let mut b = vec![kind, 0];
                b.extend((0..r.next() % 40).map(|_| r.next() as u8));
                g.unpack(&b);
                g.input(f32::NAN, r.range(-9.0, 9.0), r.next() as u8);
                g.advance(0.03);
                if i % 50 == 0 {
                    d.clear_all();
                    g.draw(&mut d);
                    assert!(g.view(0.5).iter().all(|q| q.is_finite()));
                }
            }
        }
    }

    #[test]
    fn practice_runs_and_restarts() {
        for kind in GAMES {
            let mut g = Arcade::new(kind, 0, 11, true, 0.8);
            for _ in 0..60 * 300 {
                let t = g.game.think(0.3);
                g.input(t.x, t.y, t.buttons);
                g.advance(STEP + 1e-6);
                if g.phase == Phase::Over {
                    break;
                }
            }
            assert_eq!(g.phase, Phase::Over, "game {kind}");
            g.again();
            assert_eq!(g.phase, Phase::Count);
        }
    }

    #[test]
    fn scenes_stay_small() {
        for kind in GAMES {
            let g = Arcade::new(kind, 0, 11, true, 0.5);
            let (mut s, mut d) = (Draw::new(), Draw::new());
            g.draw_scene(&mut s);
            let t = std::time::Instant::now();
            for _ in 0..100 {
                d.clear_all();
                g.draw(&mut d);
            }
            println!("game {kind}: {} still and {} moving triangles, {:?} a frame", s.solid.len() / 3, (d.solid.len() + d.clear.len()) / 3, t.elapsed() / 100);
            assert!(s.solid.len() / 3 < 40_000 && d.solid.len() / 3 < 20_000);
        }
    }
}
