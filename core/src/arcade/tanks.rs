//! Tiny Tanks: a small maze, shots that bounce, first to five.
use super::*;

const GW: usize = 11;
const GH: usize = 17;
const S: f32 = 2.0;
const GOAL: u8 = 5;
const SHOT: f32 = 9.5;
const R: f32 = 0.72;

#[derive(Clone, Copy)]
struct Shot {
    p: V3,
    vel: V3,
    left: i8,
    age: f32,
    mine: bool,
}
struct Boom {
    p: V3,
    t: f32,
    big: bool,
}
pub struct TankGame {
    me: usize,
    t: f32,
    grid: Vec<bool>,
    p: V3,
    vel: V3,
    h: f32,
    foe: V3,
    foe_to: V3,
    foe_vel: V3,
    foe_h: f32,
    foe_down: bool,
    foe_safe: bool,
    deaths: u8,
    foe_deaths: u8,
    down: f32,
    safe: f32,
    wait: f32,
    shots: Vec<Shot>,
    booms: Vec<Boom>,
    count: u8,
    last: (V3, V3),
    seen: u8,
    fresh: bool,
    held: u8,
    fx: u8,
}

fn cell(x: i32, y: i32) -> usize {
    y as usize * GW + x as usize
}
fn center(x: i32, y: i32) -> V3 {
    v((x as f32 - (GW as f32 - 1.0) * 0.5) * S, 0.0, (y as f32 - (GH as f32 - 1.0) * 0.5) * S)
}
fn maze(seed: u32) -> Vec<bool> {
    let mut rng = Rng::new(seed);
    loop {
        let mut g = vec![false; GW * GH];
        for y in 0..GH as i32 {
            for x in 0..GW as i32 {
                let edge = x == 0 || y == 0 || x == GW as i32 - 1 || y == GH as i32 - 1;
                let post = x % 2 == 0 && y % 2 == 0 && rng.f() < 0.62;
                if edge || post {
                    g[cell(x, y)] = true;
                    g[cell(GW as i32 - 1 - x, GH as i32 - 1 - y)] = true;
                    if post && !edge && rng.f() < 0.6 {
                        let (nx, ny) = if rng.f() < 0.5 { (x + 1, y) } else { (x, y + 1) };
                        g[cell(nx.min(GW as i32 - 1), ny.min(GH as i32 - 1))] = true;
                        g[cell(GW as i32 - 1 - nx.min(GW as i32 - 1), GH as i32 - 1 - ny.min(GH as i32 - 1))] = true;
                    }
                }
            }
        }
        for y in [1, 2, GH as i32 - 2, GH as i32 - 3] {
            for x in 4..7 {
                g[cell(x, y)] = false;
            }
        }
        // Every open square must be reachable, or the maze is drawn again.
        let far = flood(&g, (5, 1));
        if (0..g.len()).all(|i| g[i] || far[i] < 999) {
            return g;
        }
    }
}
/// Steps from every square to `to`.
fn flood(g: &[bool], to: (i32, i32)) -> Vec<u16> {
    let mut far = vec![999u16; g.len()];
    let mut q = std::collections::VecDeque::from([to]);
    far[cell(to.0, to.1)] = 0;
    while let Some((x, y)) = q.pop_front() {
        for (dx, dy) in [(1, 0), (-1, 0), (0, 1), (0, -1)] {
            let (a, b) = (x + dx, y + dy);
            if a < 0 || b < 0 || a >= GW as i32 || b >= GH as i32 || g[cell(a, b)] || far[cell(a, b)] != 999 {
                continue;
            }
            far[cell(a, b)] = far[cell(x, y)] + 1;
            q.push_back((a, b));
        }
    }
    far
}
fn spot(p: V3) -> (i32, i32) {
    (
        ((p.x / S + (GW as f32 - 1.0) * 0.5).round() as i32).clamp(0, GW as i32 - 1),
        ((p.z / S + (GH as f32 - 1.0) * 0.5).round() as i32).clamp(0, GH as i32 - 1),
    )
}

impl TankGame {
    pub fn new(me: usize, seed: u32) -> TankGame {
        let home = Self::home(me);
        let away = Self::home(1 - me);
        TankGame {
            me, t: 0.0, grid: maze(seed), p: home, vel: V3::default(), h: heading(v(0.0, 0.0, -home.z)), foe: away, foe_to: away, foe_vel: V3::default(),
            foe_h: heading(v(0.0, 0.0, -away.z)), foe_down: false, foe_safe: false, deaths: 0, foe_deaths: 0, down: 0.0, safe: 1.0, wait: 0.0,
            shots: Vec::new(), booms: Vec::new(), count: 0, last: (V3::default(), V3::default()), seen: 0, fresh: true, held: 0, fx: 0,
        }
    }
    fn home(who: usize) -> V3 {
        center(5, if who == 0 { GH as i32 - 2 } else { 1 })
    }
    fn wall(&self, p: V3) -> bool {
        let (x, y) = spot(p);
        self.grid[cell(x, y)]
    }
    fn block(&self, p: V3, r: f32) -> V3 {
        let mut p = p;
        let (cx, cy) = spot(p);
        for y in cy - 1..=cy + 1 {
            for x in cx - 1..=cx + 1 {
                if x < 0 || y < 0 || x >= GW as i32 || y >= GH as i32 || !self.grid[cell(x, y)] {
                    continue;
                }
                let c = center(x, y);
                let near = v(p.x.clamp(c.x - S * 0.5, c.x + S * 0.5), 0.0, p.z.clamp(c.z - S * 0.5, c.z + S * 0.5));
                let d = v(p.x - near.x, 0.0, p.z - near.z);
                if d.flat() < r && d.flat() > 1e-4 {
                    p = v(near.x, 0.0, near.z) + d.norm() * r;
                }
            }
        }
        p
    }
    fn sees(&self, a: V3, b: V3) -> bool {
        let n = ((a - b).flat() / 0.4) as i32;
        (1..n).all(|i| !self.wall(a.lerp(b, i as f32 / n as f32)))
    }
    fn tank(&self, d: &mut Draw, p: V3, h: f32, col: Col, trim: Col, flash: bool) {
        d.shadow(p + v(0.0, 0.03, 0.0), 1.25);
        if flash && (self.t * 12.0) as i32 % 2 == 0 {
            return;
        }
        let at = At::full(p, h, 0.0, 0.0, 0.92);
        d.boxy(&at, v(0.0, 0.36, 0.0), v(0.46, 0.2, 0.74), col);
        for s in [-1.0, 1.0] {
            d.boxy(&at, v(s * 0.6, 0.27, 0.0), v(0.19, 0.27, 0.88), DARK);
            for z in [-0.55, 0.0, 0.55] {
                d.drum(&at, v(s * 0.8, 0.27, z), 0.17, 0.17, 0.04, 7, true, trim);
            }
        }
        d.drum(&at, v(0.0, 0.7, 0.05), 0.44, 0.36, 0.18, 9, false, mix(col, CREAM, 0.25));
        d.boxy(&at, v(0.0, 0.70, -0.72), v(0.10, 0.10, 0.52), trim);
        d.boxy(&at, v(0.0, 0.70, -1.2), v(0.15, 0.14, 0.1), trim);
        d.heart(&At::full(at.at(v(0.0, 0.92, 0.05)), h, -1.571, 0.0, 1.0), V3::default(), 0.24, 0.07, trim);
    }
}

impl Game for TankGame {
    fn step(&mut self, dt: f32, inp: Input) {
        self.t += dt;
        let press = inp.buttons & !self.held;
        self.held = inp.buttons;
        let s = if self.me == 0 { 1.0 } else { -1.0 };
        let over = self.outcome().is_some();
        self.safe = (self.safe - dt).max(0.0);
        self.wait = (self.wait - dt).max(0.0);
        if self.down > 0.0 {
            self.down -= dt;
            if self.down <= 0.0 && !over {
                self.p = Self::home(self.me);
                self.h = heading(v(0.0, 0.0, -self.p.z));
                self.vel = V3::default();
                self.safe = 1.6;
            }
        } else if !over {
            let push = v(inp.x * s, 0.0, inp.y * s);
            let l = push.flat().min(1.0);
            if l > 0.15 {
                self.h += turn(self.h, heading(push)) * ease(9.0, dt);
            }
            let ahead = if l > 0.15 { dir(self.h) * (4.6 * l * turn(self.h, heading(push)).cos().max(0.0)) } else { V3::default() };
            self.vel = self.vel.lerp(ahead, ease(10.0, dt));
            self.p = self.block(self.p + self.vel * dt, R);
            let live = self.shots.iter().filter(|b| b.mine).count();
            if press & BTN_A != 0 && self.wait <= 0.0 && live < 4 {
                self.wait = 0.32;
                let d = dir(self.h);
                let from = self.p + d * 1.0 + v(0.0, 0.64, 0.0);
                if !self.wall(from) {
                    self.shots.push(Shot { p: from, vel: d * SHOT, left: 2, age: 0.0, mine: true });
                    self.last = (from, d * SHOT);
                    self.count = self.count.wrapping_add(1);
                    self.fx |= FX_TAP;
                }
            }
        }
        let mut keep = Vec::with_capacity(self.shots.len());
        for mut b in core::mem::take(&mut self.shots) {
            b.age += dt;
            let nx = b.p + v(b.vel.x * dt, 0.0, 0.0);
            let nz = b.p + v(0.0, 0.0, b.vel.z * dt);
            let (hx, hz) = (self.wall(nx), self.wall(nz));
            let corner = !hx && !hz && self.wall(b.p + b.vel * dt);
            if hx || corner {
                b.vel.x = -b.vel.x;
            }
            if hz || corner {
                b.vel.z = -b.vel.z;
            }
            if hx || hz || corner {
                b.left -= 1;
                self.booms.push(Boom { p: b.p, t: 0.22, big: false });
            }
            b.p = b.p + b.vel * dt;
            if b.left < 0 || b.age > 5.0 {
                continue;
            }
            if (b.p - self.foe).flat() < 0.8 && !self.foe_down && !self.foe_safe && (b.mine || b.age > 0.35) {
                self.booms.push(Boom { p: b.p, t: 0.22, big: false });
                continue;
            }
            // Your own bounced shot counts too. Mind the corners.
            if (b.p - self.p).flat() < 0.78 && self.down <= 0.0 && self.safe <= 0.0 && !over && (!b.mine || b.age > 0.35) {
                self.deaths += 1;
                self.down = 1.4;
                self.booms.push(Boom { p: self.p, t: 0.7, big: true });
                self.fx |= FX_HIT;
                continue;
            }
            keep.push(b);
        }
        self.shots = keep;
        for b in &mut self.booms {
            b.t -= dt;
        }
        self.booms.retain(|b| b.t > 0.0);
        self.foe_to = self.foe_to + self.foe_vel * dt;
        self.foe = if (self.foe - self.foe_to).flat() > 5.0 { self.foe_to } else { self.foe.lerp(self.foe_to, ease(13.0, dt)) };
    }
    fn draw(&self, d: &mut Draw) {
        if self.down <= 0.0 {
            d.blob(self.p + v(0.0, 0.05, 0.0), 1.6, GOLD, 0.4);
            self.tank(d, self.p, self.h, RED, GOLD, self.safe > 0.0);
        }
        if !self.foe_down {
            self.tank(d, self.foe, self.foe_h, rgb(0x4E8FD8), CREAM, self.foe_safe);
        }
        for b in &self.shots {
            d.ball(&At::new(b.p, 0.0), V3::default(), v(0.17, 0.17, 0.17), if b.mine { GOLD } else { rgb(0xBFE0FF) });
            d.blob(v(b.p.x, 0.05, b.p.z), 0.6, if b.mine { GOLD } else { rgb(0x7FB6F2) }, 0.5);
        }
        for b in &self.booms {
            let (len, n, size) = if b.big { (0.7, 12, 2.0) } else { (0.22, 5, 0.6) };
            let k = 1.0 - b.t / len;
            for i in 0..n {
                let a = i as f32 * 2.399;
                let q = b.p + v(a.cos() * k * size, 0.4 + (i % 3) as f32 * 0.5 * k * size * 0.5, a.sin() * k * size);
                d.boxy(&At::full(q, a + k * 5.0, k * 6.0, 0.0, 1.0 - k), V3::default(), v(1.0, 1.0, 1.0) * if b.big { 0.24 } else { 0.1 }, if i % 2 == 0 { GOLD } else { ROSE });
            }
        }
    }
    fn scene(&self, d: &mut Draw) {
        let up = v(0.0, -400.0, 0.0);
        let g = 60.0;
        d.quad(v(-g, -0.4, -g), v(g, -0.4, -g), v(g, -0.4, g), v(-g, -0.4, g), up, rgb(0x2A1626));
        for y in 0..GH as i32 {
            for x in 0..GW as i32 {
                let c = center(x, y);
                let h = S * 0.5;
                if self.grid[cell(x, y)] {
                    let at = At::new(c, 0.0);
                    let edge = x == 0 || y == 0 || x == GW as i32 - 1 || y == GH as i32 - 1;
                    let col = if edge { rgb(0x7B2F54) } else { rgb(0xC25478) };
                    d.boxy(&at, v(0.0, 0.45, 0.0), v(h, 0.55, h), col);
                    d.boxy(&at, v(0.0, 1.06, 0.0), v(h * 0.9, 0.07, h * 0.9), mix(col, CREAM, 0.35));
                } else {
                    let col = if (x + y) & 1 == 0 { rgb(0x55304C) } else { rgb(0x4B2A44) };
                    d.quad(c + v(-h, 0.0, -h), c + v(h, 0.0, -h), c + v(h, 0.0, h), c + v(-h, 0.0, h), up, col);
                }
            }
        }
    }
    fn camera(&self, aspect: f32) -> (V3, V3, f32) {
        let s = if self.me == 0 { 1.0 } else { -1.0 };
        let fov = 0.62f32;
        let far = ((GW as f32 * S * 0.5 + 0.8) / (aspect * (fov * 0.5).tan())).clamp(44.0, 90.0);
        (v(0.0, far * 0.94, s * far * 0.32), v(0.0, 0.0, s * 1.4), fov)
    }
    fn look(&self) -> Look {
        Look { top: rgb(0x2A1230), low: rgb(0x2A1626), fog: 0.0 }
    }
    fn pack(&self, w: &mut Wr) {
        for x in [self.p.x, self.p.z, self.vel.x, self.vel.z, self.last.0.x, self.last.0.z, self.last.1.x, self.last.1.z] {
            w.f(x, 32.0);
        }
        w.f(turn(0.0, self.h), 3.2);
        w.u8(self.deaths);
        w.u8(self.count);
        w.u8((self.down > 0.0) as u8 | ((self.safe > 0.0) as u8) << 1);
    }
    fn unpack(&mut self, r: &mut Rd) {
        self.foe_to = v(r.f(32.0), 0.0, r.f(32.0));
        self.foe_vel = v(r.f(32.0), 0.0, r.f(32.0));
        let from = v(r.f(32.0), 0.64, r.f(32.0));
        let vel = v(r.f(32.0), 0.0, r.f(32.0));
        self.foe_h = r.f(3.2);
        let deaths = r.u8();
        let n = r.u8();
        let f = r.u8();
        if deaths > self.foe_deaths {
            self.booms.push(Boom { p: self.foe, t: 0.7, big: true });
            self.fx |= FX_GOOD;
        }
        self.foe_deaths = deaths;
        self.foe_down = f & 1 != 0;
        self.foe_safe = f & 2 != 0;
        if self.fresh {
            self.fresh = false;
            self.seen = n;
        }
        if n != self.seen {
            self.seen = n;
            self.shots.push(Shot { p: from, vel, left: 2, age: 0.0, mine: false });
        }
    }
    fn outcome(&self) -> Option<Outcome> {
        match (self.deaths >= GOAL, self.foe_deaths >= GOAL) {
            (true, true) => Some(Outcome::Draw),
            (true, _) => Some(Outcome::Lose),
            (_, true) => Some(Outcome::Win),
            _ => None,
        }
    }
    fn hud(&self) -> Hud {
        let live = self.shots.iter().filter(|b| b.mine).count() as f32;
        Hud { mine: self.foe_deaths as f32, theirs: self.deaths as f32, a: 4.0 - live, b: 0.0, c: 0.0 }
    }
    fn fx(&mut self) -> u8 {
        core::mem::take(&mut self.fx)
    }
    fn think(&self, level: f32) -> Input {
        let s = if self.me == 0 { 1.0 } else { -1.0 };
        let far = flood(&self.grid, spot(self.foe));
        let (x, y) = spot(self.p);
        let near = (self.foe - self.p).flat();
        let sees = !self.foe_down && self.sees(self.p, self.foe);
        let mut go = V3::default();
        if sees && near < 11.0 {
            go = (self.foe - self.p).norm() * if near > 4.0 { 0.7 } else { 0.2 };
        } else {
            let mut best = (far[cell(x, y)], center(x, y));
            for (dx, dy) in [(1, 0), (-1, 0), (0, 1), (0, -1)] {
                let (a, b) = (x + dx, y + dy);
                if a >= 0 && b >= 0 && a < GW as i32 && b < GH as i32 && far[cell(a, b)] < best.0 {
                    best = (far[cell(a, b)], center(a, b));
                }
            }
            if best.0 < 999 {
                go = (best.1 - self.p).norm();
            }
        }
        for b in &self.shots {
            let to = self.p - b.p;
            if to.flat() < 2.0 + level * 2.5 && to.dot(b.vel) > 0.0 && (!b.mine || b.age > 0.3) {
                let side = v(-b.vel.z, 0.0, b.vel.x).norm();
                go = side * if to.dot(side) >= 0.0 { 1.0 } else { -1.0 };
            }
        }
        let lined = turn(self.h, heading(self.foe - self.p)).abs() < 0.16;
        let fire = sees && lined && (self.t * (0.8 + level)).fract() < 0.1;
        Input { x: go.x * s * (0.6 + 0.4 * level), y: go.z * s * (0.6 + 0.4 * level), buttons: if fire { BTN_A } else { 0 } }
    }
}
