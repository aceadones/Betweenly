//! Our little one in the Hangout: half bunny, half kitten. It walks behind whoever it is with, in their footsteps, and is
//! carried where it cannot walk. Both phones work out its steps by themselves; only whom it is with is sent.
use super::draw::rgb;
use super::math::*;
use super::mesh::{Mesh, Tf};
use super::pet::{self, Look, Pose};
use core::f32::consts::{PI, TAU};

const SMALL: f32 = 0.66;

/// What whoever it is with is doing.
pub enum Lead {
    /// On foot (or swimming), at a place and not in the air.
    Walk { p: V3, yaw: f32, swim: bool, air: bool },
    /// It sits here: on a lap, in the back of the car, or on somebody's arm.
    Hold(Tf),
    /// It lies here, and whether the lights are out.
    Lie(Tf, bool),
}
#[derive(Default)]
pub struct Kid {
    /// It exists on my phone, and on my partner's.
    pub mine: bool,
    pub theirs: bool,
    /// It is with me. `seq` counts the changes.
    pub with_me: bool,
    pub seq: u8,
    pub p: V3,
    yaw: f32,
    speed: f32,
    step: f32,
    trail: std::collections::VecDeque<V3>,
    /// 0 walking, 1 sitting, 2 lying, and how far it has got into it.
    how: u8,
    at: Tf,
    move_t: f32,
    from: V3,
    idle: f32,
    sleepy: bool,
    swim: bool,
    /// Counts down while it waves, and while everybody celebrates.
    pub wave: f32,
    pub party: f32,
}
impl Kid {
    pub fn here(&self) -> bool {
        self.mine || self.theirs
    }
    pub fn place(&mut self, p: V3) {
        self.p = p;
        self.trail.clear();
        self.how = 0;
        self.move_t = 1.0;
    }
    pub fn step(&mut self, dt: f32, t: f32, lead: Lead) {
        self.wave = (self.wave - dt).max(0.0);
        self.party = (self.party - dt).max(0.0);
        self.move_t = (self.move_t + dt * 2.6).min(1.0);
        let how = match &lead {
            Lead::Walk { .. } => 0,
            Lead::Hold(_) => 1,
            Lead::Lie(..) => 2,
        };
        if how != self.how {
            (self.how, self.move_t, self.from) = (how, 0.0, self.p);
            self.trail.clear();
        }
        match lead {
            Lead::Walk { p, yaw, swim, air } => {
                self.swim = swim;
                self.sleepy = false;
                let d = p - self.p;
                if d.len() > 9.0 || !self.p.x.is_finite() {
                    self.place(p - dir(yaw) * 0.9 + dir(yaw + PI / 2.0) * 0.6);
                    return;
                }
                if !air && self.trail.back().is_none_or(|q| (*q - p).len() > 0.3) {
                    self.trail.push_back(p);
                }
                while self.trail.len() > 1 && (self.trail[0] - self.p).flat() < 0.35 {
                    self.trail.pop_front();
                }
                let near = d.flat() < 1.15 && d.y.abs() < 0.8;
                let to = self.trail.front().copied().unwrap_or(p);
                let go = to - self.p;
                let want = if near { 0.0 } else { (d.len() * 2.4).clamp(1.2, 7.0) };
                self.speed = lerp(self.speed, want, ease(8.0, dt));
                let l = go.flat();
                if l > 0.02 && self.speed > 0.05 {
                    let s = (self.speed * dt).min(l);
                    self.p = self.p + v(go.x, 0.0, go.z) * (s / l);
                    self.yaw += turn(self.yaw, heading(go)) * ease(12.0, dt);
                } else if d.flat() > 0.2 {
                    self.yaw += turn(self.yaw, heading(d)) * ease(4.0, dt);
                }
                let y = if near { p.y } else { to.y };
                self.p.y = lerp(self.p.y, if swim { p.y + 0.25 } else if air { self.p.y } else { y }, ease(12.0, dt));
                self.step += self.speed * dt * 4.2;
                self.idle = if near { self.idle + dt } else { 0.0 };
                // A small joy every few seconds, when everybody stands still.
                let hop = if self.party > 0.0 { (t * 7.0).sin().abs() * 0.35 } else if self.idle % 7.0 > 5.6 { ((self.idle % 7.0 - 5.6) * 4.5).sin().abs() * 0.24 } else { 0.0 };
                let spin = if self.idle % 14.0 > 12.6 { (self.idle % 14.0 - 12.6) / 1.4 * TAU } else { 0.0 };
                self.at = Tf::new(self.p + v(0.0, hop, 0.0), self.yaw + spin, 0.0, 0.0);
            }
            Lead::Hold(a) | Lead::Lie(a, _) => {
                self.sleepy = matches!(lead, Lead::Lie(_, true));
                self.swim = false;
                self.speed = 0.0;
                let k = self.move_t;
                let k = k * k * (3.0 - 2.0 * k);
                let from = if (self.from - a.p).len() > 6.0 { a.p } else { self.from };
                self.p = from.lerp(a.p, k) + v(0.0, (k * PI).sin() * 0.5, 0.0);
                self.at = Tf { p: self.p, ..a };
            }
        }
    }
    pub fn draw(&self, m: &mut Mesh, t: f32) {
        let run = (self.speed / 4.0).clamp(0.0, 1.0);
        let (s, c) = self.step.sin_cos();
        let (sit, lie) = (self.how == 1, self.how == 2);
        let sink = if self.swim { -0.55 } else if sit { -0.10 } else { s.abs() * 0.07 * run };
        let at = self.at.then(&Tf::new(v(0.0, sink, 0.0), 0.0, -run * 0.10, c * 0.07 * run)).scaled(SMALL);
        let mut q = Pose::rest(t, 2);
        q.sit = sit;
        q.ears = -run * 0.3 + (t * 1.3).sin() * 0.05;
        if lie && self.sleepy {
            q.eyes = 0.06;
        }
        if self.party > 0.0 {
            q.eyes = 0.1;
        }
        for (i, k) in [-1.0f32, 1.0].into_iter().enumerate() {
            let up = if self.party > 0.0 { 1.0 } else if i == 1 { self.wave.min(1.0) } else { 0.0 };
            q.arm[i] = (s * k * 0.6 * run - if sit { 0.5 } else { 0.0 }, 0.30 + up * (2.0 + (t * 12.0 + k).sin() * 0.3));
            q.leg[i] = ((c * k).max(0.0) * 0.15 * run, s * k * 0.24 * run);
        }
        let from = m.v.len();
        pet::build(m, &at, &Look { skin: 2, stage: 0, ..Look::default() }, &q, false);
        for x in &mut m.v[from..] {
            for c in &mut x.c[..3] {
                let k = *c as f32 / 255.0;
                *c = (k * (0.30 + 0.70 * k) * 255.0) as u8;
            }
        }
        if lie {
            m.egg(&self.at, v(0.0, 0.06, 0.20), v(0.42, 0.34, 0.44), 12, 0.0, rgb(0x8FB8E0));
        }
    }
}
