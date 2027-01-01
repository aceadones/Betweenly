//! JNI bridge for the arcade games and their live link. One game at a time.
//! DATA-FLOW: no network or disk here. Kotlin moves the sealed packets.
use crate::arcade::{live::Live, pet::Look, soft::Soft, Arcade};
use jni::objects::{JByteArray, JByteBuffer, JClass, JFloatArray, JIntArray};
use jni::sys::{jboolean, jfloat, jint};
use jni::JNIEnv;
use std::sync::{Mutex, MutexGuard};

#[derive(Default)]
struct Stage {
    game: Option<Arcade>,
    live: Option<Live>,
    kind: u8,
    voice: Vec<u8>,
}
/// The first byte of a voice packet. Game packets begin with the game's number, which is far below this.
const VOICE: u8 = 0x56;
static STAGE: Mutex<Stage> = Mutex::new(Stage { game: None, live: None, kind: 0, voice: Vec::new() });
fn stage() -> MutexGuard<'static, Stage> {
    STAGE.lock().unwrap_or_else(|e| e.into_inner())
}
#[cfg(target_os = "android")]
static GL: Mutex<Option<crate::arcade::gl::Gl>> = Mutex::new(None);

fn bytes<'l>(env: &mut JNIEnv<'l>, b: &[u8]) -> JByteArray<'l> {
    env.byte_array_from_slice(b).unwrap_or_default()
}

/// Seven numbers for each pet: animal, age, sad, and what it wears in the four places.
fn looks(env: &JNIEnv, a: &JIntArray) -> ([Look; 2], usize) {
    let mut raw = [-1i32; 14];
    let n = (env.get_array_length(a).unwrap_or(0) as usize / 7).clamp(1, 2);
    if env.get_int_array_region(a, 0, &mut raw[..n * 7]).is_err() {
        let _ = env.exception_clear();
    }
    let one = |r: &[i32]| Look { skin: r[0].clamp(0, 1) as u8, stage: r[1].clamp(0, 3) as u8, sad: r[2] > 0, wear: core::array::from_fn(|i| r[3 + i].clamp(-1, 127) as i8) };
    ([one(&raw[..7]), one(&raw[7..])], n)
}
/// Kept for the small pictures that follow each other quickly. Larger ones are rare and give their memory back.
static SOFT: Mutex<Option<Soft>> = Mutex::new(None);
fn picture(env: &JNIEnv, out: &JByteBuffer, w: jint, h: jint, draw: impl FnOnce(&mut Soft, &mut [u8], usize, usize)) {
    let (Ok(p), Ok(size)) = (env.get_direct_buffer_address(out), env.get_direct_buffer_capacity(out)) else { return };
    if p.is_null() || !(1..=1024).contains(&w) || !(1..=1024).contains(&h) || size < (w * h * 4) as usize {
        return;
    }
    // SAFETY: the buffer belongs to the caller, is this large, and nobody else uses it during the call.
    let px = unsafe { core::slice::from_raw_parts_mut(p, size) };
    let mut s = SOFT.lock().unwrap_or_else(|e| e.into_inner());
    draw(s.get_or_insert_with(Soft::default), px, w as usize, h as usize);
    if w * h > 90_000 {
        *s = None;
    }
}
/// Draws one or two pets into a direct buffer of w * h * 4 bytes.
#[no_mangle]
pub extern "system" fn Java_com_nextlayer_betweenly_ArcadeCore_petPicture<'l>(env: JNIEnv<'l>, _c: JClass<'l>, out: JByteBuffer<'l>, w: jint, h: jint, look: JIntArray<'l>, act: jint, t: jfloat) {
    let (l, n) = looks(&env, &look);
    picture(&env, &out, w, h, |s, px, w, h| s.pets(px, w, h, &l[..n], act as u8, t));
}
/// Draws one accessory into a direct buffer of w * h * 4 bytes.
#[no_mangle]
pub extern "system" fn Java_com_nextlayer_betweenly_ArcadeCore_petItem<'l>(env: JNIEnv<'l>, _c: JClass<'l>, out: JByteBuffer<'l>, w: jint, h: jint, id: jint) {
    picture(&env, &out, w, h, |s, px, w, h| s.item(px, w, h, id as i8));
}

/// Practice against the computer. `level` runs from 0 to 1.
#[no_mangle]
pub extern "system" fn Java_com_nextlayer_betweenly_ArcadeCore_practice<'l>(_e: JNIEnv<'l>, _c: JClass<'l>, kind: jint, seed: jint, level: jfloat) {
    let mut s = stage();
    s.live = None;
    s.kind = kind as u8;
    s.game = Some(Arcade::new(kind as u8, 0, seed as u32, true, level));
}

/// Opens the Hangout with my own pet, dressed as it is now. It works alone, and the partner appears when they come in.
#[no_mangle]
pub extern "system" fn Java_com_nextlayer_betweenly_ArcadeCore_hangout<'l>(env: JNIEnv<'l>, _c: JClass<'l>, look: JIntArray<'l>, place: jint) {
    let (looks, _) = looks(&env, &look);
    let g = Arcade::hangout(looks[0], place.clamp(0, 2) as u8);
    let mut s = stage();
    s.kind = crate::arcade::HOME;
    s.game = Some(g);
}
/// A message to the Hangout, see [crate::arcade::home::Home::ask]. -1 when it isn't open.
#[no_mangle]
pub extern "system" fn Java_com_nextlayer_betweenly_ArcadeCore_ask<'l>(_e: JNIEnv<'l>, _c: JClass<'l>, op: jint, a: jfloat, b: jfloat) -> jint {
    stage().game.as_mut().and_then(|g| g.home()).map_or(-1, |h| h.ask(op, a, b))
}

/// Gets ready to meet the partner. Returns the 16-byte room id, or nothing if the session is not usable.
#[no_mangle]
pub extern "system" fn Java_com_nextlayer_betweenly_ArcadeCore_meet<'l>(mut env: JNIEnv<'l>, _c: JClass<'l>, session: JByteArray<'l>, kind: jint) -> JByteArray<'l> {
    let raw = zeroize::Zeroizing::new(env.convert_byte_array(&session).unwrap_or_default());
    let live = if raw.len() == 80 { Live::new(&raw[..32], kind as u8).ok() } else { None };
    let room = live.as_ref().map(|l| l.room.to_vec()).unwrap_or_default();
    let mut s = stage();
    s.kind = kind as u8;
    // The Hangout stays open while the link comes and goes.
    if kind as u8 != crate::arcade::HOME {
        s.game = None;
    }
    s.live = live;
    drop(s);
    bytes(&mut env, &room)
}
#[no_mangle]
pub extern "system" fn Java_com_nextlayer_betweenly_ArcadeCore_hello<'l>(mut env: JNIEnv<'l>, _c: JClass<'l>) -> JByteArray<'l> {
    let b = stage().live.as_ref().and_then(|l| l.hello().ok()).unwrap_or_default();
    bytes(&mut env, &b)
}
/// Takes one packet. 0: not from my partner. 1: a genuine game packet. 2: the partner has just appeared, so say hello back. 3: voice, waiting in [heard].
#[no_mangle]
pub extern "system" fn Java_com_nextlayer_betweenly_ArcadeCore_receive<'l>(env: JNIEnv<'l>, _c: JClass<'l>, data: JByteArray<'l>) -> jint {
    let raw = env.convert_byte_array(&data).unwrap_or_default();
    let mut s = stage();
    let kind = s.kind;
    let Some(live) = s.live.as_mut() else { return 0 };
    let (fresh, msg) = live.open(&raw);
    if fresh {
        let (side, seed) = (live.side(), live.seed());
        if kind != crate::arcade::HOME {
            s.game = Some(Arcade::new(kind, side, seed, false, 0.0));
        }
        return 2;
    }
    let Some(m) = msg else { return 0 };
    if m.first() == Some(&VOICE) {
        s.voice = m;
        return 3;
    }
    if let Some(g) = s.game.as_mut() {
        g.unpack(&m);
    }
    1
}
/// The voice packet that [receive] has just opened.
#[no_mangle]
pub extern "system" fn Java_com_nextlayer_betweenly_ArcadeCore_heard<'l>(mut env: JNIEnv<'l>, _c: JClass<'l>) -> JByteArray<'l> {
    let b = core::mem::take(&mut stage().voice);
    bytes(&mut env, &b)
}
/// Seals a voice packet. Empty until the partner is there, or when it is no voice packet.
#[no_mangle]
pub extern "system" fn Java_com_nextlayer_betweenly_ArcadeCore_say<'l>(mut env: JNIEnv<'l>, _c: JClass<'l>, data: JByteArray<'l>) -> JByteArray<'l> {
    let raw = env.convert_byte_array(&data).unwrap_or_default();
    let b = match stage().live.as_mut() {
        Some(l) if l.ready() && raw.first() == Some(&VOICE) => l.seal(&raw).unwrap_or_default(),
        _ => Vec::new(),
    };
    bytes(&mut env, &b)
}
/// My own state, sealed and ready to send. Empty until the partner is there.
#[no_mangle]
pub extern "system" fn Java_com_nextlayer_betweenly_ArcadeCore_send<'l>(mut env: JNIEnv<'l>, _c: JClass<'l>) -> JByteArray<'l> {
    let b = {
        let s = &mut *stage();
        match (s.live.as_mut(), s.game.as_ref()) {
            (Some(l), Some(g)) if l.ready() => l.seal(&g.pack()).unwrap_or_default(),
            _ => Vec::new(),
        }
    };
    bytes(&mut env, &b)
}
#[no_mangle]
pub extern "system" fn Java_com_nextlayer_betweenly_ArcadeCore_input<'l>(_e: JNIEnv<'l>, _c: JClass<'l>, x: jfloat, y: jfloat, buttons: jint) {
    if let Some(g) = stage().game.as_mut() {
        g.input(x, y, buttons as u8);
    }
}
#[no_mangle]
pub extern "system" fn Java_com_nextlayer_betweenly_ArcadeCore_again<'l>(_e: JNIEnv<'l>, _c: JClass<'l>) {
    if let Some(g) = stage().game.as_mut() {
        g.again();
    }
}
/// Fills the 12 numbers the screen shows. False while there is no game yet.
#[no_mangle]
pub extern "system" fn Java_com_nextlayer_betweenly_ArcadeCore_hud<'l>(env: JNIEnv<'l>, _c: JClass<'l>, out: JFloatArray<'l>) -> jboolean {
    let Some(h) = stage().game.as_mut().map(|g| g.hud()) else { return 0 };
    env.set_float_array_region(&out, 0, &h).is_ok() as jboolean
}
/// Forgets the game and its keys.
#[no_mangle]
pub extern "system" fn Java_com_nextlayer_betweenly_ArcadeCore_stop<'l>(_e: JNIEnv<'l>, _c: JClass<'l>) {
    *stage() = Stage::default();
}

#[cfg(target_os = "android")]
mod screen {
    use super::*;
    static PETS: Mutex<Option<crate::arcade::pet_gl::PetGl>> = Mutex::new(None);
    /// The pet page has a fresh surface.
    #[no_mangle]
    pub extern "system" fn Java_com_nextlayer_betweenly_ArcadeCore_petInit<'l>(_e: JNIEnv<'l>, _c: JClass<'l>) {
        *PETS.lock().unwrap_or_else(|e| e.into_inner()) = Some(crate::arcade::pet_gl::PetGl::new());
    }
    #[no_mangle]
    #[allow(clippy::too_many_arguments)]
    pub extern "system" fn Java_com_nextlayer_betweenly_ArcadeCore_petFrame<'l>(env: JNIEnv<'l>, _c: JClass<'l>, w: jint, h: jint, look: JIntArray<'l>, act: jint, t: jfloat, who: jint) {
        let (l, n) = looks(&env, &look);
        if let Some(p) = PETS.lock().unwrap_or_else(|e| e.into_inner()).as_mut() {
            p.paint(w, h, &l[..n], act as u8, t, who);
        }
    }
    #[no_mangle]
    pub extern "system" fn Java_com_nextlayer_betweenly_ArcadeCore_glInit<'l>(_e: JNIEnv<'l>, _c: JClass<'l>) {
        *GL.lock().unwrap_or_else(|e| e.into_inner()) = Some(crate::arcade::gl::Gl::new());
    }
    #[no_mangle]
    pub extern "system" fn Java_com_nextlayer_betweenly_ArcadeCore_glSize<'l>(_e: JNIEnv<'l>, _c: JClass<'l>, w: jint, h: jint) {
        if let Some(g) = GL.lock().unwrap_or_else(|e| e.into_inner()).as_mut() {
            g.resize(w, h);
        }
    }
    #[no_mangle]
    pub extern "system" fn Java_com_nextlayer_betweenly_ArcadeCore_glFrame<'l>(_e: JNIEnv<'l>, _c: JClass<'l>, dt: jfloat) {
        let mut gl = GL.lock().unwrap_or_else(|e| e.into_inner());
        let Some(gl) = gl.as_mut() else { return };
        let mut s = stage();
        let Some(g) = s.game.as_mut() else { return };
        g.advance(dt);
        let (view, look) = gl.build(g);
        drop(s);
        gl.paint(&view, &look);
    }
}
