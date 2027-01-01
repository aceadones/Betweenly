//! The Hangout's world. It is one place: the city with our tower (see `city`, `skyscraper`), the garden on its roof (see `roof`),
//! and, where a road leaves the highway, a house with a pool, a garden with a pink tree, a beach, the sea and mountains.
//! The roof and the house are built around their own middle, and then moved to where they stand.
//! Everything is built from simple shapes when the screen opens, so it adds nothing to the app's size.
use super::mansion::{FRONT, HOUSE};
use super::draw::{mix, rgb, Col};
use super::math::*;
use super::mesh::{Mesh, Tf};

/// Where the house by the sea and the rooftop garden have their middle.
pub const SEASIDE: V3 = v(-300.0, 0.0, -140.0);
pub const TOP: f32 = 62.0;
pub const ROOF: V3 = v(28.0, TOP, 24.0);
/// The road from the highway to the house: where it leaves, and the turning place at its end.
pub const LANE: [V3; 2] = [v(-200.0, DECK, -134.0), v(-273.0, DECK, -134.0)];
pub const LANE_WIDE: f32 = 4.6;
pub const YARD: f32 = 9.5;
/// Where in the world you are: 0 by the sea, 1 on the roof, 2 in the city, 3 in the penthouse.
pub fn zone(p: V3) -> u8 {
    if p.y > super::penthouse::LEVELS[0] - 1.0 && p.y < TOP - 1.0 && p.x > 7.9 && p.x < 48.1 && p.z > 4.5 && p.z < 45.1 {
        return 3;
    }
    if p.y > TOP - 2.0 && (p.x - 28.0).abs() < 22.0 && (p.z - 28.0).abs() < 22.0 { 1 } else if p.x < -240.0 { 0 } else { 2 }
}
pub fn origin(zone: u8) -> V3 {
    [SEASIDE, ROOF, V3::default()][zone.min(2) as usize]
}

pub const SEA: f32 = -0.9;
pub const DECK: f32 = 0.25;
pub const UPPER: f32 = 3.75;
pub const POOL: [f32; 4] = [3.0, 11.0, -8.0, 2.0];
pub const POOL_Y: f32 = 0.08;
pub const SWING_TOP: f32 = 5.3;
pub const SWING_LEN: f32 = 4.55;
const SWINGS: [V3; 2] = [v(8.4, SWING_TOP, 14.6), v(11.0, SWING_TOP, 14.6)];

const WHITE: Col = rgb(0xF4EFEA);
const WOOD: Col = rgb(0xB98A62);
const FRAME: Col = rgb(0x2B2A30);

/// Something solid. You can stand on it, and not walk through it.
pub struct Block {
    pub a: V3,
    pub b: V3,
    pub glass: bool,
}
#[derive(Clone, Copy, PartialEq)]
pub enum Rest {
    Chair,
    Bed,
    Swing(usize),
}
pub struct Seat {
    pub p: V3,
    pub yaw: f32,
    pub rest: Rest,
    /// How far you lean back.
    pub lean: f32,
}
/// A run of triangles in `solid` that lie together, and the box around them.
#[derive(Clone, Copy)]
pub struct Part {
    pub first: u32,
    pub count: u32,
    /// From further away than this nobody can make it out.
    pub range: f32,
    /// Inside the penthouse: the other floors are mostly out of sight.
    pub inner: bool,
    pub a: V3,
    pub b: V3,
}
impl Part {
    /// Whether it is close enough to this eye to be worth drawing.
    pub fn near(&self, e: V3) -> bool {
        let q = v(e.x.clamp(self.a.x, self.b.x), e.y.clamp(self.a.y, self.b.y), e.z.clamp(self.a.z, self.b.z));
        let hidden = self.inner && (self.b.y < e.y - 4.2 || self.a.y > e.y + 3.0);
        (q - e).len() < self.range * if hidden { 0.5 } else { 1.0 }
    }
    /// Whether any of it can be inside what the matrix sees.
    pub fn seen(&self, m: &[f32; 16]) -> bool {
        let mut out = 63u8;
        for i in 0..8 {
            let p = v(if i & 1 == 0 { self.a.x } else { self.b.x }, if i & 2 == 0 { self.a.y } else { self.b.y }, if i & 4 == 0 { self.a.z } else { self.b.z });
            let f = |r: usize| m[r] * p.x + m[4 + r] * p.y + m[8 + r] * p.z + m[12 + r];
            let (x, y, z, w) = (f(0), f(1), f(2), f(3));
            out &= (x < -w) as u8 | ((x > w) as u8) << 1 | ((y < -w) as u8) << 2 | ((y > w) as u8) << 3 | ((z < -w) as u8) << 4 | ((z > w) as u8) << 5;
        }
        out == 0
    }
}
/// Corners worth drawing for nothing when that saves the graphics chip a separate order.
const GAP: u32 = 900;
/// The stretches of triangles to draw for an eye at `e` that sees what `m` sees: as few as possible.
pub fn runs(parts: &[Part], e: V3, m: &[f32; 16], mut draw: impl FnMut(u32, u32)) {
    let (mut from, mut to) = (0, 0);
    for p in parts.iter().filter(|p| p.near(e) && p.seen(m)) {
        let first = p.first as u32;
        if to == 0 || first > to + GAP {
            if to > from {
                draw(from, to - from);
            }
            from = first;
        }
        to = first + p.count as u32;
    }
    if to > from {
        draw(from, to - from);
    }
}
/// The size of a square in the index of solid things, and how far outside it they still count.
const CELL: f32 = 6.0;
const REACH: f32 = 1.7;
/// The size of a square of the world that is drawn or left out as one.
const TILE: f32 = 40.0;
/// Triangles with no side longer than the first number are left out from further away than the second.
/// How wide the squares are indoors.
const ROOM: f32 = 11.0;
const SMALL: [(f32, f32); 3] = [(0.3, 45.0), (0.6, 130.0), (f32::MAX, f32::MAX)];
const INNER: [(f32, f32); 3] = [(0.5, 16.0), (2.4, 42.0), (f32::MAX, f32::MAX)];

#[derive(Default)]
pub struct World {
    pub blocks: Vec<Block>,
    /// Which blocks are near each square, so that walking past one wall does not ask every wall in the city.
    pub(super) index: std::collections::HashMap<(i16, i16), Vec<u32>>,
    pub parts: Vec<Part>,
    pub seats: Vec<Seat>,
    pub solid: Mesh,
    pub glass: Mesh,
    pub water: Mesh,
    pub swings: Vec<V3>,
    /// The three warm lights that matter most in each zone.
    pub lamps: [Vec<[f32; 4]>; 4],
    /// Where you arrive in each zone.
    pub start: [V3; 4],
    /// The middle of each lift's floor.
    pub lifts: Vec<V3>,
    /// Where you stand to open a fridge.
    pub fridges: Vec<V3>,
    /// Where you stand to take something from a shelf in the shop.
    pub shelves: Vec<V3>,
    /// The seats that have a table in front of them, and the two of the café's table.
    pub tables: Vec<usize>,
    pub date: Vec<usize>,
    pub fountains: Vec<V3>,
    /// The highway's middle line, its points `gap` apart, and the street lamps.
    pub path: Vec<V3>,
    pub gap: f32,
    pub posts: Vec<V3>,
}

fn smooth(a: f32, b: f32, x: f32) -> f32 {
    let t = ((x - a) / (b - a)).clamp(0.0, 1.0);
    t * t * (3.0 - 2.0 * t)
}
fn bumps(x: f32, z: f32) -> f32 {
    (x * 0.31 + z * 0.17).sin() * (z * 0.27 - x * 0.11).cos()
}
/// Under the mansion or the deck, where there is no grass. `edge` makes it smaller.
pub fn under_house(x: f32, z: f32, edge: f32) -> bool {
    let inside = |[a, b, c, d]: [f32; 4]| x > a + edge && x < b - edge && z > c + edge && z < d - edge;
    inside([HOUSE[0], FRONT, HOUSE[2], HOUSE[3]]) || inside([-4.0, 12.0, -9.0, 6.0])
}
/// The height of the garden and the beach.
pub fn ground(x: f32, z: f32) -> f32 {
    // Towards the city the land stays flat, and the road lies on it.
    let city = smooth(38.0, 54.0, x);
    let shore = smooth(-11.0, -19.0, z).max(smooth(23.0, 33.0, x.abs()) * (1.0 - smooth(14.0, 34.0, z) * 0.8) * (1.0 - city));
    let hills = smooth(20.0, 46.0, z) * (4.5 + 2.0 * bumps(x * 0.7, z * 0.7)) * (1.0 - city);
    let soft = 0.16 * bumps(x, z) * smooth(6.5, 11.0, z.max(x.abs() - 6.0)) * (1.0 - city);
    let (a, b) = (LANE[1].x - SEASIDE.x, LANE[1].z - SEASIDE.z);
    let (dx, dz) = (x - x.max(a), z - b);
    let road = 1.0 - smooth(0.0, 5.0, ((dx * dx + dz * dz).sqrt() - if x > a + 8.0 { LANE_WIDE + 0.6 } else { YARD + 0.4 }).max(0.0));
    lerp(soft + hills - shore * 2.6, DECK - 0.06, road.max(city * (1.0 - smooth(-11.0, -19.0, z))))
}
impl World {
    pub(super) fn wall(&mut self, a: V3, b: V3, col: Col) {
        self.solid.cube(&Tf::ID, a, b, col);
        self.blocks.push(Block { a, b, glass: false });
    }
    pub(super) fn pane(&mut self, a: V3, b: V3) {
        self.glass.cube(&Tf::ID, a, b, rgb(0xCFE6EE));
        self.blocks.push(Block { a, b, glass: true });
    }
    pub(super) fn part(&mut self, a: V3, b: V3, col: Col) {
        self.solid.cube(&Tf::ID, a, b, col);
    }
    pub(super) fn seat(&mut self, p: V3, yaw: f32, lean: f32) {
        self.seats.push(Seat { p, yaw, rest: Rest::Chair, lean });
    }

    pub fn build() -> World {
        let mut w = World::city_drive();
        for (i, part) in [World::seaside(), World::roof()].into_iter().enumerate() {
            w.join(part, i as u8);
        }
        w.finish();
        w
    }
    /// Takes over everything in `o`, moved to where its zone stands.
    fn join(&mut self, o: World, zone: u8) {
        let at = origin(zone);
        for (to, from) in [(&mut self.solid, o.solid), (&mut self.glass, o.glass), (&mut self.water, o.water)] {
            to.v.extend(from.v.into_iter().map(|mut q| {
                q.p = [q.p[0] + at.x, q.p[1] + at.y, q.p[2] + at.z];
                q
            }));
        }
        self.blocks.extend(o.blocks.into_iter().map(|b| Block { a: b.a + at, b: b.b + at, ..b }));
        let n = self.swings.len();
        self.swings.extend(o.swings.into_iter().map(|p| p + at));
        let k = self.seats.len();
        self.tables.extend(o.tables.into_iter().map(|i| i + k));
        self.seats.extend(o.seats.into_iter().map(|s| Seat { p: s.p + at, rest: if let Rest::Swing(i) = s.rest { Rest::Swing(i + n) } else { s.rest }, ..s }));
        self.lifts.extend(o.lifts.into_iter().map(|p| p + at));
        let z = zone as usize;
        self.start[z] = o.start[z] + at;
        self.lamps[z] = o.lamps[z].iter().map(|l| [l[0] + at.x, l[1] + at.y, l[2] + at.z, l[3]]).collect();
        self.fridges.extend(o.fridges.into_iter().map(|p| p + at));
    }
    /// How high the open ground is here.
    pub fn open(&self, p: V3) -> f32 {
        let q = p - SEASIDE;
        if q.x < 38.0 && q.z > -30.0 && q.z < 50.0 { ground(q.x, q.z) } else { DECK }
    }
    /// How far outside everything we may walk (or drive) on this spot is, and the way back. None inside.
    pub fn keep(&self, p: V3, m: f32, walk: bool) -> Option<(V3, f32)> {
        let (_, out, n) = self.beside(p);
        let mut best = (out - super::drive::rail(p) + m, -n);
        let q = v(p.x.clamp(LANE[1].x, LANE[0].x), 0.0, LANE[1].z);
        for (c, r) in [(q, LANE_WIDE), (LANE[1], YARD)] {
            let d = v(c.x - p.x, 0.0, c.z - p.z);
            let l = d.flat();
            if l - r + m < best.0 {
                best = (l - r + m, d * (1.0 / l.max(1e-3)));
            }
        }
        if walk {
            let l = p - SEASIDE;
            let d = v(l.x.clamp(-23.5, 24.0) - l.x, 0.0, l.z.clamp(-14.3, 23.0) - l.z);
            if d.flat() < best.0 {
                best = (d.flat(), d * (1.0 / d.flat().max(1e-3)));
            }
        }
        (best.0 > 1e-4).then_some((best.1, best.0))
    }
    /// The solid things within [REACH] of this spot, each one once.
    pub fn near(&self, p: V3) -> impl Iterator<Item = &Block> + '_ {
        let c = ((p.x / CELL).floor() as i16, (p.z / CELL).floor() as i16);
        self.index.get(&c).into_iter().flatten().map(|i| &self.blocks[*i as usize])
    }
    /// Once everything stands: the index of solid things, and the triangles sorted into squares.
    fn finish(&mut self) {
        let cell = |x: f32| (x / CELL).floor() as i16;
        for (i, b) in self.blocks.iter().enumerate() {
            for x in cell(b.a.x - REACH)..=cell(b.b.x + REACH) {
                for z in cell(b.a.z - REACH)..=cell(b.b.z + REACH) {
                    self.index.entry((x, z)).or_default().push(i as u32);
                }
            }
        }
        let mut tiles: std::collections::BTreeMap<(i32, i32, usize, i32), Vec<super::mesh::Vx>> = Default::default();
        for t in self.solid.v.chunks_exact(3) {
            let side = |a: usize, b: usize| (v(t[a].p[0], t[a].p[1], t[a].p[2]) - v(t[b].p[0], t[b].p[1], t[b].p[2])).len();
            let long = side(0, 1).max(side(1, 2)).max(side(2, 0));
            // What is inside the penthouse is only worth drawing from close by.
            let mid = |k: usize| (t[0].p[k] + t[1].p[k] + t[2].p[k]) / 3.0;
            let c = v(mid(0), mid(1), mid(2));
            let o = c - SEASIDE;
            let [x0, x1, z0, z1] = HOUSE;
            // 1 to 3 in the penthouse, 4 and 5 in the mansion, 0 everywhere else.
            let floor = if zone(c) == 3 {
                1 + ((c.y - 46.0) / 4.5) as i32
            } else if o.x > x0 + 0.1 && o.x < x1 - 0.1 && o.z > z0 + 0.1 && o.z < z1 - 0.1 && o.y > DECK - 0.1 && o.y < 6.95 {
                if o.y < 3.3 { 4 } else { 5 }
            } else {
                0
            };
            let inner = floor > 0;
            // Small squares indoors, so that a room behind you costs nothing.
            let m = |k: usize| (mid(k) / if inner { ROOM } else { TILE }).floor() as i32;
            let k = if inner { INNER.iter().position(|s| long <= s.0) } else { SMALL.iter().position(|s| long <= s.0) };
            tiles.entry((m(0), m(2), k.unwrap_or(2), floor)).or_default().extend_from_slice(t);
        }
        self.solid.v.clear();
        for ((_, _, k, floor), t) in tiles {
            let inner = floor > 0;
            let (mut a, mut b) = (v(1e9, 1e9, 1e9), v(-1e9, -1e9, -1e9));
            for q in &t {
                a = v(a.x.min(q.p[0]), a.y.min(q.p[1]), a.z.min(q.p[2]));
                b = v(b.x.max(q.p[0]), b.y.max(q.p[1]), b.z.max(q.p[2]));
            }
            // Room for leaves in the wind.
            let air = v(0.6, 0.1, 0.6);
            self.parts.push(Part { first: self.solid.v.len() as u32, count: t.len() as u32, inner: inner && floor < 4, range: if inner { INNER[k].1 } else { SMALL[k].1 }, a: a - air, b: b + air });
            self.solid.v.extend(t);
        }
    }
    fn seaside() -> World {
        let mut w = World { solid: Mesh::new(), glass: Mesh::new(), water: Mesh::new(), swings: SWINGS.to_vec(), ..Default::default() };
        w.start[0] = v(1.6, DECK, 4.6);
        w.land();
        w.deck();
        w.mansion();
        w.garden();
        w.far();
        w
    }

    fn land(&mut self) {
        let (nx, nz) = (76, 72);
        let at = |i: usize, j: usize| {
            let (x, z) = (-38.0 + i as f32, -24.0 + j as f32);
            let y = if under_house(x, z, 0.4) { -1.6 } else { ground(x, z) };
            v(x, y, z)
        };
        let edge = |i: usize, j: usize| {
            let (x, z) = (38.0 + i as f32 * 4.0, -24.0 + j as f32);
            v(x, ground(x, z), z)
        };
        let tint = |p: V3| {
            let n = 0.5 + 0.5 * (p.x * 1.7 + (p.z * 2.3).sin()).sin() * (p.z * 1.3).cos();
            let grass = mix(rgb(0x6F9E3E), rgb(0x94B94C), n);
            let sand = mix(rgb(0xE8CFA0), rgb(0xF2DFB8), n);
            mix(sand, mix(grass, rgb(0x5B8245), smooth(2.0, 6.0, p.y)), smooth(-0.42, -0.12, p.y))
        };
        let norm = |p: V3| {
            let h = |dx: f32, dz: f32| ground(p.x + dx, p.z + dz);
            v(h(-0.6, 0.0) - h(0.6, 0.0), 1.2, h(0.0, -0.6) - h(0.0, 0.6)).norm()
        };
        for j in 0..nz {
            for i in 0..nx {
                if under_house(-37.5 + i as f32, -23.5 + j as f32, 1.5) {
                    continue;
                }
                let q = [at(i, j), at(i + 1, j), at(i + 1, j + 1), at(i, j + 1)].map(|p| self.solid.vert(p, norm(p), tint(p)));
                self.solid.v.extend([q[0], q[1], q[2], q[0], q[2], q[3]]);
            }
        }
        // The flat land between the house and the highway.
        for j in 0..nz {
            for i in 0..12 {
                let q = [edge(i, j), edge(i + 1, j), edge(i + 1, j + 1), edge(i, j + 1)].map(|p| self.solid.vert(p, norm(p), tint(p)));
                self.solid.v.extend([q[0], q[1], q[2], q[0], q[2], q[3]]);
            }
        }
        // Grass and flowers.
        let mut r = Rng::new(41);
        let petals = [rgb(0xFFF4F0), rgb(0xF58FA8), rgb(0xF7C65B), rgb(0xE24A63)];
        for i in 0..5200 {
            let (x, z) = (r.range(-26.0, 26.0), r.range(-11.5, 30.0));
            let y = ground(x, z);
            if under_house(x, z, -0.5) || y < -0.15 || (x - 2.0).abs() < 0.9 && z > 5.0 && z < 15.0 || (x - 27.0).hypot(z - 6.0) < YARD + 0.6 {
                continue;
            }
            let (h, a) = (r.range(0.16, 0.42), r.range(0.0, 6.3));
            let d = v(a.cos(), 0.0, a.sin()) * r.range(0.035, 0.06);
            let tip = v(x + r.range(-0.12, 0.12), y + h, z + r.range(-0.12, 0.12));
            let root = v(x, y - 0.03, z);
            let col = mix(rgb(0x6C9A3A), rgb(0xB4CF5E), r.f());
            let up = v(0.0, 1.0, 0.0);
            let (lo, hi) = (mix(col, rgb(0x3E6B2C), 0.45), mix(col, rgb(0xE9F09A), 0.25));
            self.solid.sway = 0.0;
            let (p, q) = (self.solid.vert(root - d, up, lo), self.solid.vert(root + d, up, lo));
            self.solid.sway = 0.35;
            let t = self.solid.vert(tip, up, hi);
            self.solid.v.extend([p, q, t]);
            if i % 17 == 0 {
                let c = petals[i / 17 % 4];
                self.solid.egg(&Tf::ID, tip, v(0.07, 0.045, 0.07), 5, 0.0, c);
            }
        }
        self.solid.sway = 0.0;
        // Stepping stones from the deck to the tree.
        for i in 0..7 {
            let (x, z) = (2.0 + (i as f32 * 1.9).sin() * 0.35 + i as f32 * 0.85, 7.2 + i as f32 * 1.15);
            let y = ground(x, z);
            self.solid.rod(&Tf::ID, v(x, y - 0.1, z), v(x, y + 0.06, z), 0.52, 0.48, 9, rgb(0xCFC6BE));
        }
    }

    fn deck(&mut self) {
        let [x0, x1, z0, z1] = POOL;
        // Planks, each with its own shade of grey wood.
        let mut r = Rng::new(7);
        let mut z = -9.0;
        while z < 5.99 {
            let n = z + 0.375;
            let parts: &[(f32, f32)] = if n > z0 && z < z1 { &[(-4.0, x0), (x1, 12.0)] } else { &[(-4.0, 12.0)] };
            for &(a, b) in parts {
                let c = mix(rgb(0xA9A3A4), rgb(0xC9BDB4), r.f());
                self.part(v(a, DECK - 0.1, z + 0.012), v(b, DECK, n - 0.012), c);
            }
            z = n;
        }
        for (a, b) in [
            (v(-4.0, -1.8, -9.0), v(x0, DECK - 0.02, 6.0)), (v(x1, -1.8, -9.0), v(12.0, DECK - 0.02, 6.0)),
            (v(x0, -1.8, -9.0), v(x1, DECK - 0.02, z0)), (v(x0, -1.8, z1), v(x1, DECK - 0.02, 6.0)),
        ] {
            self.wall(a, b, rgb(0x8A7F7C));
        }
        // The pool: a white rim, blue tiles and a shallow floor.
        self.wall(v(x0, -1.8, z0), v(x1, -1.15, z1), rgb(0x62C4DC));
        let (mut i, tile) = (0, [rgb(0x49B3D6), rgb(0x66C8E2)]);
        let mut a = x0;
        while a < x1 - 0.01 {
            let mut c = z0;
            while c < z1 - 0.01 {
                self.solid.quad(v(a, -1.14, c), v(a + 1.0, -1.14, c), v(a + 1.0, -1.14, c + 1.0), v(a, -1.14, c + 1.0), v(0.0, 1.0, 0.0), tile[i % 2]);
                i += 1;
                c += 1.0;
            }
            i += 1;
            a += 1.0;
        }
        let blue = rgb(0x58BEDB);
        for (a, b) in [
            (v(x0, -1.15, z0), v(x0 + 0.06, DECK - 0.03, z1)), (v(x1 - 0.06, -1.15, z0), v(x1, DECK - 0.03, z1)),
            (v(x0, -1.15, z0), v(x1, DECK - 0.03, z0 + 0.06)), (v(x0, -1.15, z1 - 0.06), v(x1, DECK - 0.03, z1)),
        ] {
            self.part(a, b, blue);
        }
        for (a, b) in [
            (v(x0 - 0.3, DECK, z0 - 0.3), v(x0, DECK + 0.05, z1 + 0.3)), (v(x1, DECK, z0 - 0.3), v(x1 + 0.3, DECK + 0.05, z1 + 0.3)),
            (v(x0, DECK, z0 - 0.3), v(x1, DECK + 0.05, z0)), (v(x0, DECK, z1), v(x1, DECK + 0.05, z1 + 0.3)),
        ] {
            self.part(a, b, WHITE);
        }
        self.sheet(x0, x1, z0, z1, POOL_Y, 1.0, rgb(0x2FA9D0), 0.62);
        // Two sun beds facing the pool, and two more by the sea side.
        for (i, z) in [-5.6, -4.1, -1.4, 0.1].into_iter().enumerate() {
            let t = Tf::new(v(0.9, DECK, z), core::f32::consts::FRAC_PI_2, 0.0, 0.0);
            let s = &mut self.solid;
            s.cube(&t, v(-0.48, 0.24, -1.1), v(0.48, 0.32, 1.0), WOOD);
            s.cube(&t, v(-0.44, 0.32, -1.06), v(0.44, 0.44, 0.35), WHITE);
            s.cube(&t.then(&Tf::new(v(0.0, 0.34, 0.32), 0.0, 0.62, 0.0)), v(-0.44, 0.0, 0.0), v(0.44, 0.12, 0.95), WHITE);
            s.cube(&t.then(&Tf::new(v(0.0, 0.34, 0.32), 0.0, 0.62, 0.0)), v(-0.3, 0.12, 0.62), v(0.3, 0.24, 0.9), rgb(if i % 2 == 0 { 0xF2728C } else { 0xF6D9C4 }));
            for (x, q) in [(-0.4, -0.95), (0.4, -0.95), (-0.4, 0.8), (0.4, 0.8)] {
                s.cube(&t, v(x - 0.04, 0.0, q - 0.04), v(x + 0.04, 0.26, q + 0.04), WOOD);
            }
            self.blocks.push(Block { a: v(-0.1, DECK, z - 0.48), b: v(2.0, DECK + 0.44, z + 0.48), glass: false });
            self.seat(v(0.95, DECK + 0.44, z), core::f32::consts::FRAC_PI_2, 0.5);
        }
    }

    /// Water lies as a grid, so the waves have something to move.
    pub(super) fn sheet(&mut self, x0: f32, x1: f32, z0: f32, z1: f32, y: f32, step: f32, col: Col, alpha: f32) {
        let (nx, nz) = (((x1 - x0) / step).round() as usize, ((z1 - z0) / step).round() as usize);
        for i in 0..nx {
            for j in 0..nz {
                let p = |a: usize, b: usize| v(x0 + a as f32 * step, y, z0 + b as f32 * step);
                let q = [p(i, j), p(i + 1, j), p(i + 1, j + 1), p(i, j + 1)].map(|p| {
                    let mut e = self.water.vert(p, v(0.0, 1.0, 0.0), col);
                    e.c[3] = (alpha * 255.0) as u8;
                    e
                });
                self.water.v.extend([q[0], q[1], q[2], q[0], q[2], q[3]]);
            }
        }
    }

    pub(super) fn palm(&mut self, p: V3, h: f32, lean: f32) {
        let s = &mut self.solid;
        let top = p + v(lean * h, h, lean * 0.4);
        let mut last = p;
        for i in 1..=5 {
            let k = i as f32 / 5.0;
            let q = p + v(lean * h * k * k, h * k, lean * 0.4 * k);
            s.rod(&Tf::ID, last, q, 0.085 - k * 0.02, 0.10 - k * 0.02, 7, mix(rgb(0xA98D72), rgb(0xC7AE93), (i % 2) as f32));
            last = q;
        }
        let mut r = Rng::new((p.x * 91.0) as i32 as u32 ^ (h * 77.0) as u32);
        for i in 0..30 {
            let a = i as f32 * 2.4;
            let up = r.range(0.1, 1.1);
            let (l, d) = (r.range(0.75, 1.15) * (0.5 + h * 0.22), v(a.cos(), 0.0, a.sin()));
            let side = v(-d.z, 0.0, d.x) * 0.055;
            let mid = top + d * (l * 0.55) + v(0.0, up * l * 0.55, 0.0);
            let tip = top + d * l + v(0.0, up * l * 0.35 - 0.12, 0.0);
            let n = (v(0.0, 1.0, 0.0) + d * 0.4).norm();
            let c = mix(rgb(0x3F7A3A), rgb(0x8DB64E), r.f());
            s.sway = 0.1;
            s.quad(top - side * 0.5, top + side * 0.5, mid + side, mid - side, n, c);
            s.sway = 0.3;
            s.tri(mid - side, mid + side, tip, n, mix(c, rgb(0xD9E57E), 0.3));
        }
        s.sway = 0.0;
        self.blocks.push(Block { a: p + v(-0.1, 0.0, -0.1), b: p + v(0.1, 1.8, 0.1), glass: false });
    }

    pub(super) fn kitchen(&mut self) {
        self.solid.open = 0.75;
        let (stone, door) = (rgb(0xF0ECE8), rgb(0x8C3A52));
        // Counter along the left wall, with sink and hob.
        self.wall(v(-15.0, DECK, -2.2), v(-14.2, DECK + 0.9, 2.6), door);
        self.part(v(-15.0, DECK + 0.9, -2.25), v(-14.15, DECK + 0.97, 2.6), stone);
        for i in 0..6 {
            let z = -2.15 + i as f32 * 0.8;
            self.part(v(-14.2, DECK + 0.08, z), v(-14.17, DECK + 0.84, z + 0.72), mix(door, rgb(0xC96A80), 0.25));
            self.part(v(-14.17, DECK + 0.7, z + 0.2), v(-14.14, DECK + 0.73, z + 0.52), rgb(0xE8B95E));
        }
        self.part(v(-14.85, DECK + 0.97, -0.2), v(-14.3, DECK + 0.99, 0.6), rgb(0x24222A));
        self.solid.glow = 0.35;
        for (x, z) in [(-14.7, 0.0), (-14.45, 0.0), (-14.7, 0.4), (-14.45, 0.4)] {
            self.solid.rod(&Tf::ID, v(x, DECK + 0.99, z), v(x, DECK + 1.0, z), 0.09, 0.09, 10, rgb(0xE05A3A));
        }
        self.solid.glow = 0.0;
        self.part(v(-14.85, DECK + 0.975, 1.3), v(-14.35, DECK + 0.985, 2.0), rgb(0x8C9298));
        self.solid.rod(&Tf::ID, v(-14.85, DECK + 0.97, 1.65), v(-14.85, DECK + 1.35, 1.65), 0.025, 0.025, 6, rgb(0xE8B95E));
        self.solid.rod(&Tf::ID, v(-14.85, DECK + 1.35, 1.65), v(-14.55, DECK + 1.3, 1.65), 0.025, 0.02, 6, rgb(0xE8B95E));
        // Cupboards, hood and fridge.
        self.part(v(-15.0, 2.1, -2.2), v(-14.6, 2.9, -0.3), stone);
        self.part(v(-15.0, 2.1, 0.7), v(-14.6, 2.9, 2.6), stone);
        self.part(v(-15.0, 2.2, -0.2), v(-14.5, 2.35, 0.6), rgb(0x3A3840));
        self.part(v(-14.95, 2.35, 0.05), v(-14.7, 3.45, 0.35), rgb(0x3A3840));
        self.wall(v(-15.0, DECK, 2.7), v(-14.1, 2.35, 3.7), rgb(0xD9DEE2));
        self.part(v(-14.1, 1.3, 2.8), v(-14.06, 1.32, 3.6), rgb(0x8C9298));
        self.part(v(-14.1, 1.4, 3.5), v(-14.04, 2.1, 3.54), rgb(0x8C9298));
        self.fridges.push(v(-13.3, DECK, 3.2));
        self.solid.heart(v(-14.08, 1.9, 3.1), 0.11, rgb(0xE24A63));
        // Island with two stools and a bowl of fruit.
        self.wall(v(-12.6, DECK, -0.6), v(-11.7, DECK + 0.9, 1.9), WHITE);
        self.part(v(-12.75, DECK + 0.9, -0.7), v(-11.45, DECK + 0.97, 2.0), rgb(0xC99A6C));
        self.solid.egg(&Tf::ID, v(-12.2, DECK + 1.03, 0.2), v(0.24, 0.09, 0.24), 10, 0.0, WHITE);
        for (x, z, c) in [(-12.28, 0.14, 0xE24A3A), (-12.12, 0.22, 0xF0A03C), (-12.2, 0.32, 0x9CBF4A)] {
            self.solid.egg(&Tf::ID, v(x, DECK + 1.13, z), v(0.085, 0.085, 0.085), 8, 0.0, rgb(c));
        }
        for z in [0.0, 1.3] {
            let p = v(-10.95, DECK, z);
            self.solid.rod(&Tf::ID, p, p + v(0.0, 0.03, 0.0), 0.22, 0.2, 10, FRAME);
            self.solid.rod(&Tf::ID, p, p + v(0.0, 0.62, 0.0), 0.03, 0.03, 6, FRAME);
            self.solid.rod(&Tf::ID, p + v(0.0, 0.6, 0.0), p + v(0.0, 0.7, 0.0), 0.22, 0.24, 12, rgb(0xF2728C));
            self.tables.push(self.seats.len());
            self.seat(p + v(0.0, 0.7, 0.0), -core::f32::consts::FRAC_PI_2, 0.0);
        }
        for z in [0.1, 1.2] {
            self.solid.rod(&Tf::ID, v(-12.1, 2.55, z), v(-12.1, 3.45, z), 0.012, 0.012, 4, FRAME);
            self.solid.glow = 0.8;
            self.solid.egg(&Tf::ID, v(-12.1, 2.45, z), v(0.15, 0.17, 0.15), 10, 0.0, rgb(0xFFD9A0));
            self.solid.glow = 0.0;
        }
    }

    pub(super) fn sofa(&mut self, p: V3, yaw: f32, wide: f32, col: Col) {
        let t = Tf::new(p, yaw, 0.0, 0.0);
        let s = &mut self.solid;
        let w = wide * 0.5;
        s.cube(&t, v(-w, 0.08, -0.45), v(w, 0.34, 0.45), col);
        s.cube(&t, v(-w, 0.3, 0.24), v(w, 0.86, 0.48), mix(col, WHITE, 0.12));
        for k in [-1.0, 1.0] {
            let (a, b) = (k * w, k * (w + 0.2));
            s.cube(&t, v(a.min(b), 0.08, -0.45), v(a.max(b), 0.6, 0.48), mix(col, rgb(0x2A1220), 0.1));
            s.cube(&t, v(k * w * 0.5 - w * 0.48, 0.34, -0.47), v(k * w * 0.5 + w * 0.48, 0.48, 0.25), mix(col, WHITE, 0.22));
            s.cube(&t.then(&Tf::new(v(k * w * 0.78, 0.48, 0.18), k * 0.3, 0.3, 0.0)), v(-0.19, 0.0, -0.06), v(0.19, 0.36, 0.06), rgb(if k > 0.0 { 0xF2728C } else { 0xF0B95A }));
        }
        let (a, b) = (t.at(v(-w - 0.2, 0.0, -0.45)), t.at(v(w + 0.2, 0.48, 0.48)));
        self.blocks.push(Block { a: v(a.x.min(b.x), a.y, a.z.min(b.z)), b: v(a.x.max(b.x), b.y, a.z.max(b.z)), glass: false });
        for k in [-1.0, 1.0] {
            self.seat(t.at(v(k * w * 0.42, 0.48, -0.12)), yaw, 0.12);
        }
    }

    pub(super) fn plant(&mut self, p: V3, h: f32) {
        self.solid.rod(&Tf::ID, p, p + v(0.0, 0.42, 0.0), 0.2, 0.26, 12, rgb(0xF4EFEA));
        self.blocks.push(Block { a: p + v(-0.22, 0.0, -0.22), b: p + v(0.22, 0.9, 0.22), glass: false });
        for i in 0..14 {
            let a = i as f32 * 2.4;
            let d = v(a.cos(), 0.0, a.sin());
            let (b, s) = (p + v(0.0, 0.42, 0.0), v(-d.z, 0.0, d.x) * 0.09);
            let l = h * (0.55 + 0.45 * ((i * 5 % 7) as f32 / 7.0));
            let (m, t) = (b + d * (l * 0.28) + v(0.0, l * 0.6, 0.0), b + d * (l * 0.62) + v(0.0, l * 0.82, 0.0));
            let c = mix(rgb(0x3D7B45), rgb(0x86B45A), (i % 4) as f32 / 4.0);
            self.solid.tri(b, m - s, m + s, (d + v(0.0, 0.6, 0.0)).norm(), c);
            self.solid.tri(m - s, m + s, t, (d * 0.4 + v(0.0, 1.0, 0.0)).norm(), c);
        }
    }

    fn garden(&mut self) {
        // The pink tree. Its long branch carries the two swings.
        let base = v(13.6, ground(13.6, 15.4) - 0.1, 15.4);
        let bark = rgb(0x7A4B3E);
        let bends = [base, base + v(-0.15, 1.5, 0.0), base + v(-0.5, 3.0, -0.2), base + v(-0.7, 4.8, -0.5)];
        for (i, k) in bends.windows(2).enumerate() {
            self.solid.rod(&Tf::ID, k[0], k[1], [0.62, 0.44, 0.38][i], [0.44, 0.38, 0.28][i], 10, mix(bark, rgb(0x94614F), i as f32 * 0.3));
        }
        for i in 0..6 {
            let a = i as f32 * 1.05;
            self.solid.rod(&Tf::ID, base + v(a.cos() * 1.05, -0.1, a.sin() * 1.05), base + v(0.0, 0.7, 0.0), 0.1, 0.3, 6, bark);
        }
        self.blocks.push(Block { a: base + v(-0.5, 0.0, -0.45), b: base + v(0.4, 3.0, 0.45), glass: false });
        let fork = base + v(-0.55, 3.4, -0.25);
        self.solid.rod(&Tf::ID, fork, v(11.6, SWING_TOP + 0.02, 14.6), 0.28, 0.2, 9, bark);
        self.solid.rod(&Tf::ID, v(11.6, SWING_TOP + 0.02, 14.6), v(7.2, SWING_TOP + 0.1, 14.6), 0.2, 0.11, 8, bark);
        for d in [v(2.6, 2.4, 0.9), v(1.2, 3.0, -2.0), v(-1.6, 2.9, 2.0), v(0.6, 3.2, 2.0)] {
            self.solid.rod(&Tf::ID, fork + v(0.0, 0.6, 0.0), fork + d, 0.2, 0.08, 7, bark);
        }
        let pinks = [rgb(0xF58FB0), rgb(0xFBB6CB), rgb(0xE85C86), rgb(0xD83A5C), rgb(0xFFCBDA)];
        let mut r = Rng::new(23);
        let mid = v(12.2, 7.9, 15.1);
        for i in 0..34 {
            let a = i as f32 * 2.399;
            let k = ((i as f32 + 0.5) / 34.0).sqrt();
            let p = mid + v(a.cos() * k * 4.9, (1.0 - k * k) * 2.1 + r.range(-0.5, 0.5), a.sin() * k * 4.1);
            let s = r.range(1.15, 1.75) * (1.15 - k * 0.3);
            // Red now and then, mostly pink.
            let c = pinks[if i % 9 == 4 { 3 } else { [0, 1, 0, 4, 2][i % 5] }];
            self.solid.sway = 0.12;
            self.solid.open = 0.72 + 0.28 * ((p.y - 7.2) / 3.0).clamp(0.0, 1.0);
            self.solid.egg(&Tf::ID, p, v(s, s * 0.72, s), 11, 0.10, c);
            for _ in 0..46 {
                let d = v(r.range(-1.0, 1.0), r.range(-0.9, 1.0), r.range(-1.0, 1.0)).norm();
                let q = p + v(d.x * s, d.y * s * 0.72, d.z * s) * r.range(0.98, 1.16);
                let (e, f) = (v(r.range(-1.0, 1.0), r.range(-1.0, 1.0), r.range(-1.0, 1.0)).norm(), r.range(0.13, 0.24));
                let g = e.cross(d).norm();
                self.solid.sway = 0.2;
                self.solid.tri(q - e * f, q + e * f, q + g * (f * 1.5), d, mix(c, pinks[(r.next() % 5) as usize], 0.55));
            }
        }
        self.solid.sway = 0.0;
        self.solid.open = 1.0;
        // Fallen petals on the grass.
        for _ in 0..240 {
            let (a, d) = (r.range(0.0, 6.28), r.f().sqrt() * 5.6);
            let (x, z) = (12.0 + a.cos() * d, 15.0 + a.sin() * d);
            let (q, s) = (v(x, ground(x, z) + 0.03, z), r.range(0.05, 0.1));
            self.solid.tri(q + v(s, 0.0, 0.0), q + v(-s * 0.5, 0.01, s), q + v(-s * 0.5, 0.02, -s), v(0.0, 1.0, 0.0), pinks[(r.next() % 5) as usize]);
        }
        for (i, p) in SWINGS.into_iter().enumerate() {
            self.seats.push(Seat { p: p - v(0.0, SWING_LEN, 0.0), yaw: 0.0, rest: Rest::Swing(i), lean: 0.0 });
        }
        // The bench by the beach, looking at the sea.
        let p = v(16.5, ground(16.5, -8.6), -8.6);
        let t = Tf::new(p, 0.0, 0.0, 0.0);
        for i in 0..4 {
            let z = -0.3 + i as f32 * 0.16;
            self.solid.cube(&t, v(-1.1, 0.44, z), v(1.1, 0.5, z + 0.13), mix(WOOD, rgb(0xD9A97C), (i % 2) as f32));
        }
        for i in 0..3 {
            let h = 0.64 + i as f32 * 0.17;
            self.solid.cube(&t.then(&Tf::new(v(0.0, h, 0.36), 0.0, 0.14, 0.0)), v(-1.1, 0.0, 0.0), v(1.1, 0.13, 0.05), mix(WOOD, rgb(0xD9A97C), (i % 2) as f32));
        }
        for x in [-0.95, 0.89] {
            self.solid.cube(&t, v(x, 0.0, -0.28), v(x + 0.07, 0.46, -0.2), FRAME);
            self.solid.cube(&t, v(x, 0.0, 0.3), v(x + 0.07, 1.12, 0.38), FRAME);
            self.solid.cube(&t, v(x, 0.68, -0.28), v(x + 0.07, 0.73, 0.34), FRAME);
        }
        self.blocks.push(Block { a: p + v(-1.1, 0.0, -0.3), b: p + v(1.1, 0.5, 0.4), glass: false });
        self.seat(p + v(-0.48, 0.5, -0.02), 0.0, 0.06);
        self.seat(p + v(0.48, 0.5, -0.02), 0.0, 0.06);
        // Rocks, bushes, two taller palms and garden lights.
        for (x, z, s) in [(-19.0, -11.6, 0.9), (-22.6, -8.2, 0.6), (19.6, -11.0, 0.9), (20.6, 2.0, 0.7), (-22.8, 13.0, 0.9), (4.0, 20.5, 0.8)] {
            self.solid.egg(&Tf::ID, v(x, ground(x, z) + s * 0.2, z), v(s, s * 0.7, s * 0.85), 8, 0.16, rgb(0x9C948F));
            self.blocks.push(Block { a: v(x - s * 0.7, -1.0, z - s * 0.6), b: v(x + s * 0.7, ground(x, z) + s * 0.75, z + s * 0.6), glass: false });
        }
        for (i, (x, z)) in [(-21.6, 4.2), (-21.7, 0.0), (-21.6, -4.4), (-21.7, 8.6), (-17.0, 16.6), (-12.6, 16.7), (-8.4, 16.6), (13.6, 3.0), (13.7, 0.2), (18.5, 9.0), (0.1, 13.2), (0.0, 7.9)].into_iter().enumerate() {
            let s = 0.55 + (i % 3) as f32 * 0.12;
            self.solid.sway = 0.05;
            self.solid.egg(&Tf::ID, v(x, ground(x, z) + s * 0.5, z), v(s * 1.25, s, s * 1.1), 11, 0.1, mix(rgb(0x4E8A45), rgb(0x86B14C), (i % 4) as f32 / 4.0));
            for k in 0..7 {
                let a = k as f32 * 2.4 + i as f32;
                self.solid.egg(&Tf::ID, v(x + a.cos() * s * 0.9, ground(x, z) + s * (0.75 + 0.3 * (a * 2.0).sin()), z + a.sin() * s * 0.85), v(0.08, 0.08, 0.08), 5, 0.0, rgb([0xF58FA8, 0xFFF4F0, 0xE24A63][k % 3]));
            }
        }
        self.solid.sway = 0.0;
        self.palm(v(-22.6, ground(-22.6, 10.5) - 0.1, 10.5), 7.4, -0.12);
        self.palm(v(-3.0, ground(-3.0, 18.2) - 0.1, 18.2), 8.0, 0.10);
        self.palm(v(1.8, ground(1.8, 16.6) - 0.1, 16.6), 6.6, 0.16);
        self.palm(v(-21.5, ground(-21.5, -10.6) - 0.1, -10.6), 6.2, -0.10);
        self.palm(v(14.6, ground(14.6, -6.2) - 0.1, -6.2), 4.6, -0.12);
        self.palm(v(20.5, ground(20.5, -4.0) - 0.1, -4.0), 5.8, 0.1);
        for (x, z) in [(0.6, 7.4), (4.6, 9.0), (6.2, 12.6), (14.6, -8.2), (18.4, -8.2)] {
            let y = ground(x, z);
            self.solid.rod(&Tf::ID, v(x, y - 0.1, z), v(x, y + 0.5, z), 0.03, 0.03, 6, FRAME);
            self.solid.glow = 0.85;
            self.solid.egg(&Tf::ID, v(x, y + 0.58, z), v(0.1, 0.11, 0.1), 8, 0.0, rgb(0xFFD79A));
            self.solid.glow = 0.0;
        }
    }

    /// The sea, mountains behind the garden and islands on the horizon.
    fn far(&mut self) {
        self.sheet(-60.0, 60.0, -84.0, -12.0, SEA, 6.0, rgb(0x1E7FA6), 0.9);
        for (x0, x1, z0, z1) in [(-420.0, -60.0, -84.0, 60.0), (-60.0, -24.0, -12.0, 60.0), (24.0, 48.0, -12.0, 36.0)] {
            self.sheet(x0, x1, z0, z1, SEA, 12.0, rgb(0x1A6E98), 0.94);
        }
        let mut r = Rng::new(77);
        for i in 0..26 {
            let a = -1.25 + i as f32 / 25.0 * 2.5;
            let d = 74.0 + (i % 3) as f32 * 24.0 + r.range(-5.0, 5.0);
            let p = v(a.sin() * d * 1.1, -3.0, a.cos() * d * 0.95 + 6.0);
            let h = r.range(17.0, 30.0) + (i % 3) as f32 * 11.0;
            // None of them stands on the highway.
            if p.x + h * 1.2 > 68.0 {
                continue;
            }
            self.peak(p, h * 0.95, h, i as u32 + 3, rgb([0x6E8A5A, 0x7A8690, 0x8A93A8][i % 3]), i % 3 > 0);
        }
        for (i, (x, z, s)) in [(-110.0, -150.0, 16.0), (-84.0, -170.0, 11.0), (-190.0, -90.0, 18.0)].into_iter().enumerate() {
            self.peak(v(x, -2.0, z), s * 1.9, s, 50 + i as u32, rgb(0x6F8A70), false);
        }
    }

    fn peak(&mut self, p: V3, wide: f32, h: f32, seed: u32, col: Col, snow: bool) {
        let mut r = Rng::new(seed);
        const N: usize = 11;
        let rings: [(f32, f32); 5] = [(1.0, 0.0), (0.72, 0.26), (0.44, 0.54), (0.2, 0.8), (0.0, 1.0)];
        let mut pts = [[V3::default(); N]; 5];
        for (j, (k, y)) in rings.into_iter().enumerate() {
            for (i, q) in pts[j].iter_mut().enumerate() {
                let a = (i as f32 + j as f32 * 0.5) / N as f32 * core::f32::consts::TAU;
                let w = wide * k * r.range(0.78, 1.22);
                *q = p + v(a.cos() * w, h * (y + if j > 0 && j < 4 { r.range(-0.05, 0.05) } else { 0.0 }), a.sin() * w);
            }
        }
        for j in 0..4 {
            for i in 0..N {
                let k = (i + 1) % N;
                let (a, b, c, d) = (pts[j][i], pts[j][k], pts[j + 1][k], pts[j + 1][i]);
                for t in [[a, b, c], [a, c, d]] {
                    let mut n = (t[1] - t[0]).cross(t[2] - t[0]).norm();
                    if n.y < 0.0 {
                        n = -n;
                    }
                    let y = (t[0].y + t[1].y + t[2].y) / 3.0;
                    let c = if snow && y > p.y + h * 0.66 { rgb(0xF6F1F4) } else { mix(col, rgb(0x5E6F52), r.range(0.0, 0.35)) };
                    self.solid.tri(t[0], t[1], t[2], n, c);
                }
            }
        }
    }
}

impl Mesh {
    /// A flat heart that looks along +x.
    pub(super) fn heart(&mut self, c: V3, s: f32, col: Col) {
        self.heart_on(c, s, col, v(0.0, 0.0, -1.0), v(1.0, 0.0, 0.0));
    }
    /// A flat heart on a wall that runs along x. Seen from both sides.
    pub(super) fn heart_z(&mut self, c: V3, s: f32, col: Col) {
        self.heart_on(c, s, col, v(1.0, 0.0, 0.0), v(0.0, 0.0, if c.z > 0.0 { -1.0 } else { 1.0 }));
    }
    fn heart_on(&mut self, c: V3, s: f32, col: Col, right: V3, n: V3) {
        let p = |i: usize| {
            let t = i as f32 / 24.0 * core::f32::consts::TAU;
            let x = t.sin().powi(3) * 16.0 / 17.0;
            let y = (13.0 * t.cos() - 5.0 * (2.0 * t).cos() - 2.0 * (3.0 * t).cos() - (4.0 * t).cos()) / 17.0;
            c + right * (x * s) + v(0.0, y * s, 0.0) + n * 0.02
        };
        for i in 0..24 {
            self.tri(c + n * 0.045, p(i), p(i + 1), n, col);
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn nothing_near_is_missed_and_little_is_drawn() {
        let t = std::time::Instant::now();
        let w = World::build();
        println!("built in {:?}: {} solid, {} glass, {} water", t.elapsed(), w.solid.v.len() / 3, w.glass.v.len() / 3, w.water.v.len() / 3);
        assert_eq!(w.parts.iter().map(|p| p.count as usize).sum::<usize>(), w.solid.v.len());
        assert!(w.seats.len() < 255);
        let mut r = Rng::new(3);
        for zone in 0..4 {
            let s = w.start[zone];
            for _ in 0..3000 {
                let p = s + v(r.range(-60.0, 60.0), 1.0, r.range(-60.0, 60.0));
                let close = |b: &Block| p.x > b.a.x - 1.6 && p.x < b.b.x + 1.6 && p.z > b.a.z - 1.6 && p.z < b.b.z + 1.6;
                assert_eq!(w.blocks.iter().filter(|b| close(b)).count(), w.near(p).filter(|b| close(b)).count());
            }
            // A camera at the start, looking all the way round.
            let eye = s + v(0.0, 2.5, 0.0);
            let (mut sum, mut most) = (0, 0);
            let mut calls = (0, 0);
            for i in 0..16 {
                let m = mul(&perspective(1.12, 0.45, 0.1, 900.0), &look(eye, eye + dir(i as f32 * 0.3927), v(0.0, 1.0, 0.0)));
                let mut n = 0;
                let was = w.parts.windows(2).filter(|p| { let s = |p: &Part| p.near(eye) && p.seen(&m); s(&p[1]) && !s(&p[0]) }).count();
                runs(&w.parts, eye, &m, |_, k| { n += k / 3; calls.0 += 1; });
                calls.1 += was;
                (sum, most) = (sum + n, most.max(n));
            }
            println!("zone {zone}: {} triangles drawn, at most {most}, in {} orders instead of {}", sum / 16, calls.0 / 16, calls.1 / 16);
        }
    }
}
