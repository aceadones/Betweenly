//! Sends the triangles to the graphics chip with plain OpenGL ES 2, which every phone has built in.
use super::{Arcade, Draw, Vtx};
use core::ffi::{c_char, c_int, c_uint, c_void};

type E = c_uint;
#[link(name = "GLESv2")]
extern "C" {
    pub(super) fn glCreateShader(t: E) -> c_uint;
    pub(super) fn glShaderSource(s: c_uint, n: c_int, src: *const *const c_char, len: *const c_int);
    pub(super) fn glCompileShader(s: c_uint);
    pub(super) fn glCreateProgram() -> c_uint;
    pub(super) fn glAttachShader(p: c_uint, s: c_uint);
    pub(super) fn glBindAttribLocation(p: c_uint, i: c_uint, name: *const c_char);
    pub(super) fn glLinkProgram(p: c_uint);
    pub(super) fn glGetProgramiv(p: c_uint, n: E, out: *mut c_int);
    pub(super) fn glUseProgram(p: c_uint);
    pub(super) fn glGetUniformLocation(p: c_uint, name: *const c_char) -> c_int;
    pub(super) fn glUniformMatrix4fv(l: c_int, n: c_int, t: u8, v: *const f32);
    pub(super) fn glUniform4f(l: c_int, a: f32, b: f32, c: f32, d: f32);
    pub(super) fn glGenBuffers(n: c_int, b: *mut c_uint);
    pub(super) fn glBindBuffer(t: E, b: c_uint);
    pub(super) fn glBufferData(t: E, n: isize, d: *const c_void, u: E);
    pub(super) fn glVertexAttribPointer(i: c_uint, n: c_int, t: E, norm: u8, stride: c_int, p: *const c_void);
    pub(super) fn glEnableVertexAttribArray(i: c_uint);
    pub(super) fn glDrawArrays(m: E, a: c_int, n: c_int);
    pub(super) fn glViewport(x: c_int, y: c_int, w: c_int, h: c_int);
    pub(super) fn glClear(m: E);
    pub(super) fn glClearColor(r: f32, g: f32, b: f32, a: f32);
    pub(super) fn glEnable(c: E);
    pub(super) fn glDisable(c: E);
    pub(super) fn glDepthMask(f: u8);
    pub(super) fn glBlendFunc(a: E, b: E);
}
pub(super) const ARRAY: E = 0x8892;
const VS: &[u8] = b"uniform mat4 m;uniform vec4 f;attribute vec3 p;attribute vec4 c;varying lowp vec4 k;varying lowp float g;
void main(){gl_Position=m*vec4(p,1.0);k=c;float d=gl_Position.w*f.w;g=clamp(1.0-exp(-d*d),0.0,1.0);}\0";
const FS: &[u8] = b"precision mediump float;uniform vec4 h;varying lowp vec4 k;varying lowp float g;
void main(){gl_FragColor=vec4(mix(k.rgb,h.rgb,g),k.a);}\0";
const SKY_VS: &[u8] = b"attribute vec3 p;varying mediump float y;void main(){gl_Position=vec4(p.xy,0.999,1.0);y=p.y*0.5+0.5;}\0";
const SKY_FS: &[u8] = b"precision mediump float;uniform vec4 a;uniform vec4 b;varying mediump float y;
void main(){gl_FragColor=vec4(mix(b.rgb,a.rgb,smoothstep(0.35,1.0,y)),1.0);}\0";

pub struct Gl {
    prog: c_uint,
    sky: c_uint,
    u: [c_int; 5],
    buf: [c_uint; 4],
    still: c_int,
    scene: Option<u32>,
    size: (i32, i32),
    draw: Draw,
    /// The Hangout has its own way of drawing, made when it is first opened.
    home: Option<super::home_gl::HomeGl>,
}

pub(super) unsafe fn program(vs: &[u8], fs: &[u8]) -> c_uint {
    let p = glCreateProgram();
    for (t, s) in [(0x8B31, vs), (0x8B30, fs)] {
        let h = glCreateShader(t);
        let src = s.as_ptr() as *const c_char;
        glShaderSource(h, 1, &src, core::ptr::null());
        glCompileShader(h);
        glAttachShader(p, h);
    }
    glBindAttribLocation(p, 0, c"p".as_ptr());
    glBindAttribLocation(p, 1, c"c".as_ptr());
    glBindAttribLocation(p, 2, c"n".as_ptr());
    glLinkProgram(p);
    let mut ok = 0;
    glGetProgramiv(p, 0x8B82, &mut ok);
    if ok == 0 {
        0
    } else {
        p
    }
}
unsafe fn upload(buf: c_uint, d: &[Vtx], usage: E) {
    glBindBuffer(ARRAY, buf);
    glBufferData(ARRAY, core::mem::size_of_val(d) as isize, d.as_ptr() as *const c_void, usage);
}
unsafe fn show(buf: c_uint, n: c_int) {
    glBindBuffer(ARRAY, buf);
    glVertexAttribPointer(0, 3, 0x1406, 0, 16, core::ptr::null());
    glVertexAttribPointer(1, 4, 0x1401, 1, 16, 12 as *const c_void);
    glDrawArrays(4, 0, n);
}

impl Gl {
    /// Call on the drawing thread each time a new surface is made: everything from an earlier one is gone.
    pub fn new() -> Gl {
        unsafe {
            let prog = program(VS, FS);
            let sky = program(SKY_VS, SKY_FS);
            let mut buf = [0; 4];
            glGenBuffers(4, buf.as_mut_ptr());
            let v = |x: f32, y: f32| Vtx { p: [x, y, 0.0], c: [255; 4] };
            upload(buf[0], &[v(-1.0, -1.0), v(3.0, -1.0), v(-1.0, 3.0)], 0x88E4);
            glEnableVertexAttribArray(0);
            glEnableVertexAttribArray(1);
            glBlendFunc(0x0302, 0x0303);
            let u = [
                glGetUniformLocation(prog, c"m".as_ptr()),
                glGetUniformLocation(prog, c"f".as_ptr()),
                glGetUniformLocation(sky, c"a".as_ptr()),
                glGetUniformLocation(sky, c"b".as_ptr()),
                glGetUniformLocation(prog, c"h".as_ptr()),
            ];
            Gl { prog, sky, u, buf, still: 0, scene: None, size: (1, 1), draw: Draw::new(), home: None }
        }
    }
    pub fn resize(&mut self, w: i32, h: i32) {
        self.size = (w.max(1), h.max(1));
    }
    /// Builds this frame's triangles. Kept apart from [Gl::paint] so the game is free again while the chip draws.
    pub fn build(&mut self, a: &Arcade) -> ([f32; 16], super::Look) {
        if let Some(h) = a.place() {
            let aspect = self.size.0 as f32 / self.size.1 as f32;
            let size = self.size;
            self.home.get_or_insert_with(super::home_gl::HomeGl::new).build(h, size, a.fov(aspect));
            return (a.view(aspect), a.look());
        }
        self.home = None;
        if self.scene != Some(a.scene) {
            self.scene = Some(a.scene);
            self.draw.clear_all();
            a.draw_scene(&mut self.draw);
            unsafe { upload(self.buf[1], &self.draw.solid, 0x88E4) };
            self.still = self.draw.solid.len() as c_int;
        }
        self.draw.clear_all();
        a.draw(&mut self.draw);
        (a.view(self.size.0 as f32 / self.size.1 as f32), a.look())
    }
    pub fn paint(&mut self, view: &[f32; 16], look: &super::Look) {
        if let Some(h) = self.home.as_mut() {
            h.paint(view);
            return;
        }
        unsafe {
            glViewport(0, 0, self.size.0, self.size.1);
            glClearColor(look.low[0], look.low[1], look.low[2], 1.0);
            glDepthMask(1);
            glClear(0x4100);
            glDisable(0x0B71);
            glDisable(0x0BE2);
            glUseProgram(self.sky);
            glUniform4f(self.u[2], look.top[0], look.top[1], look.top[2], 1.0);
            glUniform4f(self.u[3], look.low[0], look.low[1], look.low[2], 1.0);
            show(self.buf[0], 3);
            glEnable(0x0B71);
            glUseProgram(self.prog);
            glUniformMatrix4fv(self.u[0], 1, 0, view.as_ptr());
            glUniform4f(self.u[1], 0.0, 0.0, 0.0, look.fog);
            glUniform4f(self.u[4], look.low[0], look.low[1], look.low[2], 1.0);
            show(self.buf[1], self.still);
            upload(self.buf[2], &self.draw.solid, 0x88E0);
            show(self.buf[2], self.draw.solid.len() as c_int);
            if !self.draw.clear.is_empty() {
                glEnable(0x0BE2);
                glDepthMask(0);
                upload(self.buf[3], &self.draw.clear, 0x88E0);
                show(self.buf[3], self.draw.clear.len() as c_int);
                glDepthMask(1);
            }
        }
    }
}
impl Default for Gl {
    fn default() -> Self {
        Self::new()
    }
}
