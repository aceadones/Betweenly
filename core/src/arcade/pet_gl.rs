//! The big moving pets of the pet page, drawn by the graphics chip on a clear background. Same light as [super::soft].
use super::gl::*;
use super::mesh::{Mesh, Vx};
use super::pet::{self, Look};
use core::ffi::{c_int, c_uint, c_void};

const VS: &[u8] = b"uniform vec4 m;uniform vec4 f;attribute vec3 p;attribute vec4 c;attribute vec4 n;varying lowp vec4 k;varying mediump vec3 q;
vec3 eye(vec3 a){return vec3(-a.x,a.y*f.x+a.z*f.y,a.z*f.x-a.y*f.y);}
void main(){vec3 e=eye(p)-vec3(0.0,m.zw);float w=1.0+e.z*0.1;gl_Position=vec4(e.x*m.x,e.y*m.y,e.z*0.25*w,w);k=c;q=eye(n.xyz);}\0";
const FS: &[u8] = b"precision mediump float;varying lowp vec4 k;varying mediump vec3 q;
void main(){vec3 n=normalize(q);if(n.z>0.0)n=-n;
float d=max((dot(n,vec3(-0.4210,0.6616,-0.6215))+0.35)/1.35,0.0);float u=n.y*0.5+0.5;float e=1.0+n.z;
float r=e*e*e*(0.25+0.75*u)*0.62;float s=max(dot(n,vec3(-0.2338,0.3674,-0.9002)),0.0);float a=s*s*s*s;a=a*a*a*a;
float h=a*s*s*s*s*0.035+a*a*a*a*0.20;float g=max((k.a*255.0-128.0)/127.0,0.0)*1.4;
vec3 b=k.rgb*k.rgb;vec3 l=b*(d*vec3(0.92,0.87,0.83)+(vec3(0.40,0.33,0.35)+u*vec3(0.16,0.17,0.22))*0.92+r+g)+h;
gl_FragColor=vec4(sqrt(min(l,1.0)),1.0);}\0";

/// Make and use it on the drawing thread only. A new surface needs a new one.
pub struct PetGl {
    prog: c_uint,
    u: [c_int; 2],
    buf: c_uint,
    mesh: Mesh,
}
impl PetGl {
    pub fn new() -> PetGl {
        unsafe {
            let prog = program(VS, FS);
            let mut buf = [0; 1];
            glGenBuffers(1, buf.as_mut_ptr());
            PetGl { prog, u: [glGetUniformLocation(prog, c"m".as_ptr()), glGetUniformLocation(prog, c"f".as_ptr())], buf: buf[0], mesh: Mesh::default() }
        }
    }
    pub fn paint(&mut self, w: i32, h: i32, looks: &[Look], act: u8, t: f32, who: i32) {
        pet::together(&mut self.mesh, looks, act, t, who);
        let (w1, h1) = (w.max(1) as f32, h.max(1) as f32);
        let (k, mid) = pet::frame(looks.len(), w1, h1);
        let (s, c) = pet::TILT.sin_cos();
        let d = &self.mesh.v;
        unsafe {
            glViewport(0, 0, w, h);
            glClearColor(0.0, 0.0, 0.0, 0.0);
            glDepthMask(1);
            glClear(0x4100);
            glEnable(0x0B71);
            glDisable(0x0BE2);
            glUseProgram(self.prog);
            glUniform4f(self.u[0], 2.0 * k / w1, 2.0 * k / h1, mid.y, mid.z);
            glUniform4f(self.u[1], c, s, 0.0, 0.0);
            glBindBuffer(ARRAY, self.buf);
            glBufferData(ARRAY, core::mem::size_of_val(&d[..]) as isize, d.as_ptr() as *const c_void, 0x88E0);
            let step = core::mem::size_of::<Vx>() as c_int;
            glVertexAttribPointer(0, 3, 0x1406, 0, step, core::ptr::null());
            glVertexAttribPointer(1, 4, 0x1401, 1, step, 12 as *const c_void);
            glVertexAttribPointer(2, 4, 0x1400, 1, step, 16 as *const c_void);
            (0..3).for_each(|i| glEnableVertexAttribArray(i));
            glDrawArrays(4, 0, d.len() as c_int);
        }
    }
}
