//! Our helicopter. It waits on the helipad over the penthouse, flies both of us anywhere, and lands on any roof or lawn.
//!
//! A [Ride] like the cars, with its own way of moving: `gas` is how fast the rotor turns (0 to 1), `spin` where it is.
use super::draw::{rgb, Col};
use super::drive::{Ride, BRAKE, GAS};
use super::math::*;
use super::mesh::{Mesh, Tf};
use super::world::{World, DECK, SEA, SEASIDE};
use core::f32::consts::{PI, TAU};

/// Its number among the vehicles.
pub const HELI: usize = 4;
/// As high as it goes, and as far: x0, x1, z0, z1.
const TOP: f32 = 112.0;
const AREA: [f32; 4] = [-345.0, 190.0, -190.0, 190.0];
const FAST: f32 = 24.0;
/// How wide it is from its middle, for walls and for people on foot.
pub const ROUND: f32 = 1.9;

/// What it would stand on here: a roof, the ground, or just over the sea.
pub fn under(w: &World, p: V3) -> f32 {
    let mut y = w.open(p).max(SEA + 0.5);
    for (x, z) in [(0.0f32, 0.0f32), (1.1, 1.1), (-1.1, 1.1), (1.1, -1.1), (-1.1, -1.1)] {
        let q = p + v(x, 0.0, z);
        for b in w.near(q) {
            if q.x > b.a.x && q.x < b.b.x && q.z > b.a.z && q.z < b.b.z && b.b.y < p.y + 0.7 && b.b.y > y {
                y = b.b.y;
            }
        }
    }
    y
}

/// One moment of flying. The stick turns it and sends it forward, GAS climbs and BRAKE comes down. Let go of all of it and
/// it hangs in the air. Without a pilot it comes down by itself. Returns how hard it touched something.
pub fn step(r: &mut Ride, w: &World, dt: f32, x: f32, y: f32, buttons: u8, pilot: bool) -> f32 {
    let (up, down) = (buttons & GAS != 0, buttons & BRAKE != 0);
    (r.brake, r.hand) = (down, false);
    let floor = under(w, r.p);
    let high = r.p.y - floor;
    let on_ground = high < 0.06;
    // The rotor needs a moment before it carries, and it stops when nobody is left.
    let want = if pilot || !on_ground { 1.0 } else { 0.0 };
    r.gas = if r.gas < want { (r.gas + dt * 0.75).min(want) } else { (r.gas - dt * 0.30).max(want) };
    let bend = |x: f32| x * (0.45 + 0.55 * x.abs());
    let (x, y) = (bend(x.clamp(-1.0, 1.0)), bend(y.clamp(-1.0, 1.0)));
    let f = dir(r.yaw);
    let was = r.v;
    if on_ground && !(up && r.gas > 0.85) {
        r.v = V3::default();
        r.r = lerp(r.r, 0.0, ease(8.0, dt));
    } else {
        // Near the ground it is careful, so that it sets down where you mean it to.
        let care = (0.35 + high * 0.13).min(1.0);
        let go = f * (if y > 0.0 { y * FAST } else { y * 9.0 } * care);
        let rise = if up { 8.0 } else if down { -(1.4 + high * 0.45).min(8.0) } else if pilot { 0.0 } else { -(1.2 + high * 0.30).min(5.0) };
        let k = ease(0.95, dt);
        r.v.x += (go.x - r.v.x) * k;
        r.v.z += (go.z - r.v.z) * k;
        r.v.y += (rise - r.v.y) * ease(2.2, dt);
        r.r += (x * 1.25 - r.r) * ease(3.2, dt);
    }
    r.wheel = lerp(r.wheel, x, ease(8.0, dt));
    r.yaw = turn(0.0, r.yaw + r.r * dt);
    r.p = r.p + r.v * dt;
    let mut hard = 0.0f32;
    // Walls: its nose, its tail and both sides feel for them.
    let side = v(-f.z, 0.0, f.x);
    for (d, size) in [(f * 1.3, 1.5f32), (f * -1.5, 1.3), (f * -4.2, 0.6), (side * 1.2, 1.2), (side * -1.2, 1.2)] {
        let c = r.p + d;
        for b in w.near(c) {
            if b.b.y < r.p.y + 0.7 || b.a.y > r.p.y + 2.9 {
                continue;
            }
            let near = v(c.x.clamp(b.a.x, b.b.x), 0.0, c.z.clamp(b.a.z, b.b.z));
            let q = v(c.x - near.x, 0.0, c.z - near.z);
            let l = q.flat();
            if l < size {
                let n = if l > 1e-3 { q * (1.0 / l) } else { -v(r.v.x, 0.0, r.v.z).norm() };
                r.p = r.p + n * (size - l);
                let into = r.v.dot(n);
                if into < 0.0 {
                    r.v = r.v - n * (into * 1.35);
                    hard = hard.max(-into);
                }
            }
        }
    }
    // A ceiling above, and the floor below.
    if r.v.y > 0.0 && w.near(r.p).any(|b| r.p.x > b.a.x && r.p.x < b.b.x && r.p.z > b.a.z && r.p.z < b.b.z && b.a.y > r.p.y + 2.0 && b.a.y < r.p.y + 3.3) {
        r.v.y = -1.0;
    }
    let floor = under(w, r.p);
    if r.p.y <= floor {
        hard = hard.max(-r.v.y - 2.0);
        r.p.y = floor;
        r.v = V3::default();
    }
    let [x0, x1, z0, z1] = AREA;
    for (p, v, a, b) in [(&mut r.p.x, &mut r.v.x, x0, x1), (&mut r.p.z, &mut r.v.z, z0, z1), (&mut r.p.y, &mut r.v.y, SEA, TOP)] {
        if *p < a || *p > b {
            *p = p.clamp(a, b);
            *v = 0.0;
        }
    }
    dress(r, dt, (r.v - was) * (1.0 / dt));
    hard
}
/// The turning rotor, and the body leaning into where it goes.
pub fn dress(r: &mut Ride, dt: f32, push: V3) {
    r.spin = (r.spin + r.gas * r.gas * 27.0 * dt).rem_euclid(TAU);
    let f = dir(r.yaw);
    let fly = (r.gas * 1.2).min(1.0);
    let lean = v((r.r * r.forward() * 0.016 + push.dot(v(-f.z, 0.0, f.x)) * 0.01).clamp(-0.45, 0.45), 0.0, -(push.dot(f) * 0.022 + r.forward() * 0.006).clamp(-0.24, 0.30) * fly);
    r.lean = r.lean.lerp(lean, ease(3.5, dt));
}
/// Where we sit: the pilot on the left.
pub fn seat(r: &Ride, role: u8) -> Tf {
    r.tf(false).then(&Tf::new(v(if role == 0 { -0.5 } else { 0.5 }, 0.96, -0.30), 0.0, 0.0, 0.0))
}

/// A round cabin with wide open sides, a long tail and runners. `on`: somebody sits in it.
pub fn draw(m: &mut Mesh, r: &Ride, on: bool) {
    let t = r.tf(false);
    let (rose, cream, dark, gold) = (rgb(0xE0607E), rgb(0xFBEDE2), rgb(0x2B222B), rgb(0xD9AE62));
    // Slices of the body: where along it, half as wide, its foot and its top.
    let slice = |m: &mut Mesh, s: &[(f32, f32, f32, f32)], from: f32, to: f32, col: Col| {
        let n = 10;
        let p = |q: &(f32, f32, f32, f32), i: usize| {
            let a = lerp(from, to, i as f32 / n as f32);
            let (mid, h) = ((q.2 + q.3) * 0.5, (q.3 - q.2) * 0.5);
            v(a.sin() * q.1, mid - a.cos() * h, q.0)
        };
        for w in s.windows(2) {
            for i in 0..n {
                let (a, b, c, d) = (p(&w[0], i), p(&w[0], i + 1), p(&w[1], i + 1), p(&w[1], i));
                let mid = (a + c) * 0.5 - v(0.0, (w[0].2 + w[0].3) * 0.5, (w[0].0 + w[1].0) * 0.5);
                let mut k = (b - a).cross(d - a).norm();
                if k.dot(mid) < 0.0 {
                    k = -k;
                }
                m.quad(t.at(a), t.at(b), t.at(c), t.at(d), t.dir(k), col);
            }
        }
    };
    let hull = [(-2.15f32, 0.10f32, 1.00f32, 1.16f32), (-2.0, 0.55, 0.76, 1.55), (-1.55, 0.95, 0.58, 2.15), (-0.8, 1.14, 0.50, 2.66), (0.2, 1.18, 0.48, 2.80), (1.0, 1.10, 0.54, 2.74), (1.7, 0.75, 0.90, 2.50), (2.3, 0.34, 1.50, 2.28)];
    // The bowl below all the way, the roof above, and the back closed.
    slice(m, &hull, -1.35, 1.35, rose);
    slice(m, &hull[3..], PI - 0.95, PI + 0.95, rose);
    slice(m, &hull[5..], 0.9, PI - 0.5, rose);
    slice(m, &hull[5..], -PI + 0.5, -0.9, rose);
    slice(m, &hull[2..6], -1.45, -1.28, cream);
    slice(m, &hull[2..6], 1.28, 1.45, cream);
    m.cube(&t, v(-0.98, 0.66, -1.5), v(0.98, 0.72, 1.3), dark);
    // The frame of the windscreen and of the doors.
    for k in [-1.0f32, 1.0] {
        m.rod(&t, v(0.62 * k, 1.42, -1.78), v(0.70 * k, 2.46, -0.86), 0.035, 0.035, 6, cream);
        m.rod(&t, v(1.13 * k, 1.42, 0.62), v(0.84 * k, 2.50, 0.62), 0.045, 0.045, 6, cream);
        m.rod(&t, v(1.05 * k, 1.34, -1.05), v(0.72 * k, 2.44, -0.86), 0.03, 0.03, 6, cream);
        // Seats in front, and one bench behind for the little one.
        m.cube(&t, v(0.5 * k - 0.36, 0.72, -0.62), v(0.5 * k + 0.36, 0.94, 0.14), cream);
        m.cube(&t, v(0.5 * k - 0.36, 0.90, 0.12), v(0.5 * k + 0.36, 1.66, 0.26), cream);
        // Runners, with a bent nose.
        m.rod(&t, v(1.12 * k, 0.07, -1.45), v(1.12 * k, 0.07, 1.35), 0.06, 0.06, 7, gold);
        m.rod(&t, v(1.12 * k, 0.07, -1.45), v(1.10 * k, 0.30, -1.85), 0.06, 0.05, 7, gold);
        for z in [-0.75f32, 0.75] {
            m.rod(&t, v(0.60 * k, 0.62, z), v(1.12 * k, 0.08, z), 0.05, 0.05, 6, gold);
        }
    }
    m.rod(&t, v(0.0, 1.38, -2.02), v(0.0, 2.62, -0.86), 0.03, 0.03, 6, cream);
    m.cube(&t, v(-0.62, 0.72, 0.62), v(0.62, 0.94, 1.16), cream);
    // The panel, and a stick that follows your thumb.
    m.cube(&t, v(-0.70, 0.95, -1.62), v(0.70, 1.28, -1.34), dark);
    m.glow = 0.6;
    for (x, c) in [(-0.48f32, rgb(0x6A2B47)), (-0.12, rgb(0x3D5E8C)), (0.24, rgb(0x3E6F5C))] {
        m.cube(&t, v(x, 1.02, -1.345), v(x + 0.28, 1.21, -1.33), c);
    }
    m.glow = 0.0;
    m.rod(&t, v(-0.5, 0.72, -0.84), v(-0.5 + r.wheel * 0.12, 1.16, -0.90), 0.022, 0.028, 6, dark);
    m.egg(&t, v(-0.5 + r.wheel * 0.12, 1.20, -0.90), v(0.045, 0.06, 0.045), 8, 0.0, rose);
    // The tail with its fins, a heart on each side, and its small rotor.
    m.rod(&t, v(0.0, 1.96, 1.8), v(0.0, 2.28, 5.0), 0.34, 0.12, 10, rose);
    for (a, b, c) in [(v(0.0, 2.20, 4.55), v(0.0, 3.25, 5.45), v(0.0, 2.25, 5.25)), (v(0.0, 2.25, 4.75), v(0.0, 1.62, 5.30), v(0.0, 2.20, 5.25))] {
        for k in [-1.0f32, 1.0] {
            let o = v(0.045 * k, 0.0, 0.0);
            m.tri(t.at(a + o), t.at(b + o), t.at(c + o), t.dir(v(k, 0.0, 0.0)), cream);
        }
    }
    m.cube(&t, v(-0.75, 2.12, 4.05), v(0.75, 2.17, 4.45), cream);
    m.glow = 0.25;
    for k in [-1.0f32, 1.0] {
        let q = t.then(&Tf::new(v(1.17 * k, 1.06, 0.95), PI * 0.5 * -k, 0.0, 0.0));
        for i in 0..16 {
            let p = |i: usize| {
                let a = i as f32 / 16.0 * TAU;
                v(a.sin().powi(3) * 0.24, (13.0 * a.cos() - 5.0 * (2.0 * a).cos() - 2.0 * (3.0 * a).cos() - (4.0 * a).cos()) / 17.0 * 0.24, -0.02)
            };
            m.tri(q.at(v(0.0, 0.0, -0.02)), q.at(p(i)), q.at(p(i + 1)), q.dir(v(0.0, 0.0, -1.0)), cream);
        }
    }
    m.glow = 0.0;
    let small = t.then(&Tf::new(v(0.16, 2.34, 5.05), 0.0, r.spin * 3.0, 0.0));
    m.rod(&small, v(-0.1, 0.0, 0.0), v(0.03, 0.0, 0.0), 0.06, 0.06, 7, dark);
    m.cube(&small, v(0.0, -0.58, -0.05), v(0.02, 0.58, 0.05), cream);
    m.cube(&small, v(0.0, -0.05, -0.58), v(0.02, 0.05, 0.58), cream);
    // The mast and four long blades that hang a little when they rest.
    m.rod(&t, v(0.0, 2.72, 0.15), v(0.0, 3.18, 0.15), 0.16, 0.08, 9, dark);
    m.egg(&t, v(0.0, 3.2, 0.15), v(0.17, 0.10, 0.17), 10, 0.0, gold);
    let droop = (1.0 - r.gas) * 0.055;
    for i in 0..4 {
        let b = t.then(&Tf::new(v(0.0, 3.18, 0.15), r.spin + i as f32 * PI * 0.5, 0.0, 0.0)).then(&Tf::new(V3::default(), 0.0, -droop, 0.0));
        m.cube(&b, v(-0.05, -0.02, -0.6), v(0.05, 0.02, -0.1), dark);
        m.cube(&b, v(-0.13, -0.012, -4.2), v(0.13, 0.012, -0.6), rgb(0x3A3440));
        m.cube(&b, v(-0.13, -0.014, -4.4), v(0.13, 0.014, -4.0), rose);
    }
    // Lights: red left, green right, white at the tail, and one that looks down in front.
    m.glow = if on || r.gas > 0.1 { 1.0 } else { 0.15 };
    m.egg(&t, v(-1.2, 1.30, -0.3), v(0.06, 0.06, 0.06), 6, 0.0, rgb(0xFF3B4A));
    m.egg(&t, v(1.2, 1.30, -0.3), v(0.06, 0.06, 0.06), 6, 0.0, rgb(0x59F29A));
    m.egg(&t, v(0.0, 3.25, 5.45), v(0.06, 0.06, 0.06), 6, 0.0, rgb(0xFFFFFF));
    m.egg(&t, v(0.0, 0.70, -1.86), v(0.15, 0.13, 0.12), 8, 0.0, rgb(0xFFF3D6));
    m.glow = 0.0;
}
/// The blur of the blades, and the light on the ground below.
pub fn blur(m: &mut Mesh, r: &Ride, w: &World, dark: f32) {
    if r.gas > 0.35 {
        let t = r.tf(false);
        let a = (r.gas - 0.35) * 0.22;
        let p = |i: usize| {
            let (s, c) = (i as f32 / 28.0 * TAU).sin_cos();
            t.at(v(c * 4.4, 3.2, 0.15 + s * 4.4))
        };
        for i in 0..28 {
            m.flat([t.at(v(0.0, 3.2, 0.15)), p(i), p(i + 1)], rgb(0xCFC6D8), [a * 0.2, a, a]);
        }
    }
    let y = under(w, r.p);
    if dark > 0.3 && r.gas > 0.1 && r.p.y - y < 40.0 {
        let c = v(r.p.x, y + 0.07, r.p.z) + dir(r.yaw) * (2.0 + (r.p.y - y) * 0.35);
        let (size, a) = (1.6 + (r.p.y - y) * 0.16, 0.34 * dark * (1.0 - (r.p.y - y) / 42.0));
        for i in 0..20 {
            let p = |i: usize| {
                let (s, k) = (i as f32 / 20.0 * TAU).sin_cos();
                c + v(k * size, 0.0, s * size)
            };
            m.flat([c, p(i), p(i + 1)], rgb(0xFFE2B0), [a, 0.0, 0.0]);
        }
    }
}
/// Over the mansion's garden or any other spot of grass by the sea.
#[cfg(test)]
pub fn lawn() -> V3 {
    v(SEASIDE.x + 16.0, DECK, SEASIDE.z + 8.0)
}
