//! Draws the Hangout: one sun with real shadows, water that mirrors the sky, and a soft glow around bright light.
//! Uses OpenGL ES 3, which every phone this app runs on has. No pictures are loaded: all of it is worked out.
use super::home::{Home, Sky};
use super::math::*;
use super::mesh::{Mesh, Vx};
use core::ffi::{c_char, c_int, c_uint, c_void};

type E = c_uint;
#[link(name = "GLESv3")]
extern "C" {
    fn glCreateShader(t: E) -> c_uint;
    fn glShaderSource(s: c_uint, n: c_int, src: *const *const c_char, len: *const c_int);
    fn glCompileShader(s: c_uint);
    fn glGetShaderiv(p: c_uint, n: E, out: *mut c_int);
    fn glGetShaderInfoLog(s: c_uint, n: c_int, len: *mut c_int, out: *mut u8);
    fn glDeleteShader(s: c_uint);
    fn glCreateProgram() -> c_uint;
    fn glAttachShader(p: c_uint, s: c_uint);
    fn glLinkProgram(p: c_uint);
    fn glUseProgram(p: c_uint);
    fn glGetUniformLocation(p: c_uint, name: *const c_char) -> c_int;
    fn glUniformMatrix4fv(l: c_int, n: c_int, t: u8, v: *const f32);
    fn glUniform4fv(l: c_int, n: c_int, v: *const f32);
    fn glUniform1i(l: c_int, a: c_int);
    fn glGenBuffers(n: c_int, b: *mut c_uint);
    fn glBindBuffer(t: E, b: c_uint);
    fn glBufferData(t: E, n: isize, d: *const c_void, u: E);
    fn glVertexAttribPointer(i: c_uint, n: c_int, t: E, norm: u8, stride: c_int, p: *const c_void);
    fn glEnableVertexAttribArray(i: c_uint);
    fn glDisableVertexAttribArray(i: c_uint);
    fn glDrawArrays(m: E, a: c_int, n: c_int);
    fn glViewport(x: c_int, y: c_int, w: c_int, h: c_int);
    fn glClear(m: E);
    fn glClearColor(r: f32, g: f32, b: f32, a: f32);
    fn glEnable(c: E);
    fn glDisable(c: E);
    fn glDepthMask(f: u8);
    fn glDepthFunc(f: E);
    fn glBlendFunc(a: E, b: E);
    fn glPolygonOffset(a: f32, b: f32);
    fn glGenTextures(n: c_int, t: *mut c_uint);
    fn glDeleteTextures(n: c_int, t: *const c_uint);
    fn glBindTexture(t: E, id: c_uint);
    fn glActiveTexture(t: E);
    fn glTexStorage2D(t: E, l: c_int, f: E, w: c_int, h: c_int);
    fn glTexParameteri(t: E, n: E, v: c_int);
    fn glGenFramebuffers(n: c_int, f: *mut c_uint);
    fn glDeleteFramebuffers(n: c_int, f: *const c_uint);
    fn glBindFramebuffer(t: E, f: c_uint);
    fn glGetIntegerv(n: E, out: *mut c_int);
    fn glFramebufferTexture2D(t: E, a: E, tt: E, id: c_uint, l: c_int);
    fn glFramebufferRenderbuffer(t: E, a: E, rt: E, id: c_uint);
    fn glGenRenderbuffers(n: c_int, r: *mut c_uint);
    fn glDeleteRenderbuffers(n: c_int, r: *const c_uint);
    fn glBindRenderbuffer(t: E, r: c_uint);
    fn glRenderbufferStorageMultisample(t: E, s: c_int, f: E, w: c_int, h: c_int);
    fn glBlitFramebuffer(a: c_int, b: c_int, c: c_int, d: c_int, e: c_int, f: c_int, g: c_int, h: c_int, m: E, l: E);
    fn glInvalidateFramebuffer(t: E, n: c_int, a: *const E);
}
#[link(name = "log")]
extern "C" {
    fn __android_log_write(p: c_int, tag: *const c_char, text: *const c_char) -> c_int;
}
const ARRAY: E = 0x8892;
const TEX: E = 0x0DE1;
const FB: E = 0x8D40;
const RB: E = 0x8D41;
const BLEND: E = 0x0BE2;
const DEPTH: E = 0x0B71;

/// Shared by every program. `s` holds: 0 sun direction + night, 1 sun colour + rain, 2 zenith + wind, 3 horizon + time,
/// 4 eye + lamp strength, 5 near shadow's centre, 6.. lamps.
const HEAD: &str = "#version 300 es
precision highp float;precision mediump int;
uniform mat4 m;uniform mat4 w1;uniform mat4 w2;uniform vec4 s[9];
#define SUN s[0].xyz
#define NIGHT s[0].w
#define RAIN s[1].w
#define WIND s[2].w
#define T s[3].w
#define EYE s[4].xyz
#define CITY s[5].w
float hash(vec2 p){p=fract(p*vec2(123.34,456.21));p+=dot(p,p+45.32);return fract(p.x*p.y);}
float noise(vec2 p){vec2 i=floor(p),f=fract(p);f=f*f*(3.0-2.0*f);return mix(mix(hash(i),hash(i+vec2(1,0)),f.x),mix(hash(i+vec2(0,1)),hash(i+vec2(1,1)),f.x),f.y);}
vec3 air(vec3 d){float u=max(d.y,0.0);float k=max(dot(d,SUN),0.0);
 vec3 c=mix(s[3].rgb,s[2].rgb,1.0-exp(-u*3.6));
 return c*c+s[1].rgb*(pow(k,6.0)*0.10+pow(k,40.0)*0.16)*(1.0-RAIN*0.8);}
vec4 pack(vec3 c){return vec4(sqrt(min(c,vec3(4.0)))*0.5,1.0);}
";
const BODY_VS: &str = "layout(location=0) in vec3 p;layout(location=1) in vec4 c;layout(location=2) in vec4 n;
out vec3 P;out vec4 C;out vec3 N;out vec3 A;out vec3 B;out float W;
void main(){vec3 q=p;W=n.w;float b=max(n.w,0.0)*(0.25+WIND);
 q.xz+=vec2(0.86,0.51)*b*(sin(T*1.7+p.x*0.45+p.z*0.35)*0.6+sin(T*3.9+p.x*1.3+p.y)*0.25+0.35*WIND);
 P=q;C=c;N=n.xyz;vec3 o=q+n.xyz*0.05;A=(w1*vec4(o,1.0)).xyz*0.5+0.5;B=(w2*vec4(q+n.xyz*0.02,1.0)).xyz*0.5+0.5;gl_Position=m*vec4(q,1.0);}";
const LIGHT: &str = "in vec3 P;in vec4 C;in vec3 N;in vec3 A;in vec3 B;in float W;out vec4 o;
uniform highp sampler2DShadow t1;uniform highp sampler2DShadow t2;
float shade(){float a=1.0;vec2 e=abs(A.xy-0.5);
 if(max(e.x,e.y)<0.495&&A.z<1.0){vec2 k=vec2(1.1/2048.0,0.0);a=(texture(t1,A+vec3(k.xy,0))+texture(t1,A-vec3(k.xy,0))+texture(t1,A+vec3(k.yx,0))+texture(t1,A-vec3(k.yx,0)))*0.25;
  a=mix(a,1.0,smoothstep(0.42,0.495,max(e.x,e.y)));}
 e=abs(B.xy-0.5);if(max(e.x,e.y)<0.49&&B.z<1.0)a*=texture(t2,B);return a;}
vec3 fog(vec3 c,vec3 d,float l){float f=1.0-exp(-pow(l*mix(0.0052,0.0024,CITY)*(1.0+RAIN*1.6),1.5));return mix(c,air(normalize(vec3(d.x,max(d.y,0.02),d.z))),f);}
";
/// The city: lit windows on every wall, and streets with lamps and moving cars, all without a single extra triangle.
/// Far away the windows melt into an even glow, so nothing flickers.
const TOWN_FS: &str = "
vec3 town(vec3 n){
 if(n.y>0.5){if(P.y>-55.0)return vec3(0.0);
  vec2 d=(abs(fract(P.xz/26.0)-0.5)*26.0);vec2 g=fract(P.xz/26.0)-0.5;vec3 c=vec3(0.0);
  for(int i=0;i<2;i++){float e=i==0?g.x*26.0:g.y*26.0;float a=i==0?P.z:P.x;float id=floor((i==0?P.x:P.z)/26.0);
   float road=1.0-smoothstep(4.6,5.2,abs(e));
   float side=step(0.0,e);float u=a/17.0+(side*2.0-1.0)*T*(0.45+0.25*hash(vec2(id,side)))+hash(vec2(id,side+5.0))*9.0;
   float cell=floor(u);float car=step(0.42,hash(vec2(cell,id+side*31.0)))*smoothstep(0.16,0.0,abs(fract(u)-0.5))*smoothstep(1.3,0.2,abs(abs(e)-2.2));
   c+=mix(vec3(1.0,0.16,0.10),vec3(1.0,0.88,0.66),side)*car*2.4;
   float lamp=smoothstep(0.32,0.0,abs(fract(a/13.0)-0.5))*smoothstep(1.9,0.0,abs(abs(e)-4.6));
   c+=vec3(1.0,0.58,0.24)*(road*0.085+lamp*0.85);}
  return c;}
 vec2 u=vec2(abs(n.x)>0.5?P.z:P.x,P.y);float sd=floor(C.r*255.0+0.5)*1.7+C.b*91.0;
 vec2 g=u/vec2(1.55,2.7);vec2 id=floor(g),f=fract(g),e=fwidth(g);float far=clamp(max(e.x,e.y)*1.6-0.25,0.0,1.0);
 vec2 q=smoothstep(vec2(0.17)-e*0.5,vec2(0.17)+e*0.5,f)*(1.0-smoothstep(vec2(0.80)-e*0.5,vec2(0.80)+e*0.5,f));
 float h=hash(id+sd);float busy=0.40+0.30*hash(vec2(sd,2.0));
 vec3 w=mix(vec3(1.0,0.60,0.26),vec3(0.62,0.80,1.0),step(0.84,hash(id*1.3+sd+3.0)));
 return mix(w*q.x*q.y*step(busy,h)*(0.25+1.25*h*h),vec3(0.95,0.64,0.38)*(1.0-busy)*0.24,far);}
";
const SOLID_FS: &str = "void main(){vec3 n=normalize(N);vec3 v=P-EYE;float l=length(v);v/=l;
 vec3 base=C.rgb*C.rgb;float g=max(C.a*255.0-128.0,0.0)/127.0;float open=g>0.0?1.0:C.a*2.0;
 float k=dot(n,SUN);float sh=k>-0.25?shade():0.0;
 float d=max(k*0.82+0.18,0.0)*sh;
 vec3 up=s[2].rgb*s[2].rgb*0.55+s[3].rgb*s[3].rgb*0.42;
 vec3 amb=mix(s[3].rgb*s[3].rgb*vec3(0.34,0.30,0.25),up,n.y*0.5+0.5)*(0.35+0.65*open)*1.05+vec3(0.012,0.014,0.024);
 vec3 L=s[1].rgb*d+amb;
 float rim=pow(1.0-max(dot(n,-v),0.0),3.0);L+=s[1].rgb*rim*0.16*sh+up*rim*0.18*open;
 for(int i=6;i<9;i++){vec3 q=s[i].xyz-P;float r=dot(q,q);
  float in1=step(-15.3,P.x)*step(P.x,s[i].w)*step(-8.3,P.z)*step(P.z,4.3)*step(abs(P.y-s[i].y+1.3),2.1);in1=mix(in1,step(-1.0,P.y),CITY);
  L+=mix(vec3(1.0,0.62,0.30),vec3(0.62,0.44,0.33),CITY)*in1*s[4].w*(0.45+0.55*max(dot(n,normalize(q)),0.0))*2.6/(1.0+r*0.16);}
 if(W<0.0&&W>-0.5)L+=vec3(1.0,0.60,0.30)*(-W*2.3)*(0.12+0.88*NIGHT)*(0.45+0.55*max(n.y,0.0))*1.25;
 vec3 c=base*L;
 c=mix(c,base*(1.1+g*(1.3+NIGHT*1.6)),g>0.0?min(g+0.35,1.0):0.0);
 if(W<-0.5){c=c*mix(1.0,0.55,NIGHT)+town(n)*(0.10+1.05*NIGHT);}
 o=pack(fog(c,v,l));}";
const WATER_FS: &str = "void main(){vec3 v=P-EYE;float l=length(v);v/=l;
 float far=clamp(1.0-l/95.0,0.05,1.0);float pool=step(-0.3,P.y);
 vec2 q=P.xz*(1.0+pool*0.8);float t=T*(1.0-pool*0.35);
 vec2 g=vec2(cos(q.x*0.9+t*1.1+q.y*0.4)*0.35+cos(q.x*2.3-t*1.6+q.y*1.7)*0.30,cos(q.y*1.1-t*0.9+q.x*0.5)*0.35+cos(q.y*2.7+t*1.9-q.x*1.3)*0.30);
 g+=(vec2(noise(q*2.6+t*0.7),noise(q*2.6-t*0.6+7.0))-0.5)*1.5;
 vec3 n=normalize(vec3(g.x,11.0/(0.35+0.65*far)-pool*2.0,g.y));
 vec3 r=reflect(v,n);r.y=abs(r.y);
 float f=0.03+0.97*pow(1.0-max(dot(n,-v),0.0),5.0);float sh=l<60.0?shade():1.0;
 vec3 up=s[2].rgb*s[2].rgb*0.6+s[3].rgb*s[3].rgb*0.4;
 vec3 deep=C.rgb*C.rgb*(up*0.95+s[1].rgb*0.34*max(SUN.y,0.0)*(0.4+0.6*sh));
 float ca=pool*pow(1.0-abs(noise(q*1.7+t*0.35)-noise(q*1.7-t*0.3+3.7)),9.0);deep+=s[1].rgb*ca*0.16*sh*max(SUN.y,0.0);
 float foam=0.0;if(CITY<0.5&&pool<0.5&&l<70.0){float y=P.z+sin(P.x*0.35)*0.7+sin(T*0.7+P.x*0.12)*0.8;foam=smoothstep(0.55,0.8,noise(vec2(P.x*1.3,P.z*2.2+T*0.4)))*smoothstep(-19.0,-15.0,y)*0.75;}
 float sp=pow(max(dot(r,SUN),0.0),220.0)*6.0+pow(max(dot(r,SUN),0.0),28.0)*0.32;
 vec3 c=mix(deep,air(r),f)+s[1].rgb*sp*mix(0.15,1.0,sh)+up*foam*1.6;
 c+=vec3(0.10,0.62,0.72)*pool*NIGHT*0.34;
 if(CITY>0.5){vec2 k=vec2(v.x/max(-v.z,0.05)*70.0,0.0);float a=noise(k)*noise(k*3.1);float rip=0.35+0.65*noise(vec2(P.x*0.25,P.z*0.55+T*0.8));
  c+=mix(vec3(1.0,0.55,0.25),vec3(0.55,0.62,1.0),noise(k*0.6+9.0))*a*a*rip*smoothstep(-110.0+s[8].w,-236.0+s[8].w,P.z)*NIGHT*2.6;}
 o=vec4(pack(fog(c,v,l)).rgb,clamp(C.a+f*0.5+foam,0.0,1.0));}";
const GLASS_FS: &str = "void main(){vec3 n=normalize(N);vec3 v=normalize(P-EYE);if(dot(n,v)>0.0)n=-n;vec3 r=reflect(v,n);
 float f=0.05+0.75*pow(1.0-max(dot(n,-v),0.0),4.0);float sp=pow(max(dot(r,SUN),0.0),160.0);
 o=vec4(pack(air(vec3(r.x,abs(r.y),r.z))*0.9+s[1].rgb*sp*3.0).rgb,min(0.07+f*0.55+sp,0.9));}";
const FLAT_VS: &str = "layout(location=0) in vec3 p;layout(location=1) in vec4 c;layout(location=2) in vec4 n;out vec4 C;out float G;void main(){C=c;G=max(n.w,0.0);gl_Position=m*vec4(p,1.0);}";
const FLAT_FS: &str = "in vec4 C;in float G;out vec4 o;void main(){vec3 l=(s[1].rgb*0.5+s[2].rgb*0.35+s[3].rgb*0.3+0.12)*mix(1.0,1.5,NIGHT);l=mix(l,vec3(5.5),G);o=vec4(pack(C.rgb*C.rgb*l).rgb,C.a);}";
const DARK_VS: &str = "layout(location=0) in vec3 p;void main(){gl_Position=m*vec4(p,1.0);}";
const DARK_FS: &str = "void main(){}";
/// `m` holds the camera's right, up and forward here.
const SKY_VS: &str = "layout(location=0) in vec3 p;out vec3 D;void main(){gl_Position=vec4(p.xy,0.99999,1.0);D=(m*vec4(p.xy,1.0,0.0)).xyz;}";
const SKY_FS: &str = "in vec3 D;out vec4 o;void main(){vec3 d=normalize(D);vec3 c=air(d);float k=max(dot(d,SUN),0.0);
 if(d.y>0.0){
  vec2 q=d.xz/(d.y+0.12)*1.25+vec2(T*0.006*(1.0+WIND),T*0.003);
  float n=noise(q)*0.52+noise(q*2.1+4.0)*0.27+noise(q*4.3-T*0.01)*0.14+noise(q*8.7)*0.07;
  float a=smoothstep(0.52-RAIN*0.35,0.78-RAIN*0.2,n)*smoothstep(0.0,0.16,d.y);
  vec2 sq=d.xy*190.0+d.z*71.0;float st=hash(floor(sq));st=step(0.9975,st)*smoothstep(0.34,0.08,length(fract(sq)-0.5))*1.5*NIGHT*(0.6+0.4*sin(T*2.0+st*900.0));
  c+=vec3(st)*(1.0-a)*smoothstep(0.0,0.2,d.y)*1.2;
  vec3 w=s[3].rgb*s[3].rgb*0.62+s[2].rgb*s[2].rgb*0.2+s[1].rgb*(0.20+0.55*pow(k,5.0))*(1.0-0.55*n);
  c=mix(c,w,a*0.82);
  float r=mix(0.99945,0.99968,NIGHT);c+=s[1].rgb*smoothstep(r,r+0.00022,k)*(1.0-a*0.8)*mix(5.0,9.0,NIGHT);}
 o=pack(c);}";
const POST_VS: &str = "layout(location=0) in vec3 p;out vec2 U;void main(){gl_Position=vec4(p.xy,0.0,1.0);U=p.xy*0.5+0.5;}";
/// Only what is brighter than the rest glows. s[0].xy is one dot of the picture it reads.
const BRIGHT_FS: &str = "in vec2 U;out vec4 o;uniform sampler2D t1;vec3 g(vec2 d){vec3 c=texture(t1,U+d*s[0].xy).rgb*2.0;return c*c;}
void main(){vec3 c=(g(vec2(-1,-1))+g(vec2(1,-1))+g(vec2(-1,1))+g(vec2(1,1)))*0.25;float l=max(c.r,max(c.g,c.b));c*=smoothstep(1.15,2.5,l);o=vec4(sqrt(min(c,vec3(4.0)))*0.5,1.0);}";
const BLUR_FS: &str = "in vec2 U;out vec4 o;uniform sampler2D t1;vec3 g(float d){vec3 c=texture(t1,U+d*s[0].xy).rgb;return c*c;}
void main(){vec3 c=g(0.0)*0.227+(g(1.385)+g(-1.385))*0.316+(g(3.231)+g(-3.231))*0.0703;o=vec4(sqrt(c),1.0);}";
const LAST_FS: &str = "in vec2 U;out vec4 o;uniform sampler2D t1;uniform sampler2D t2;uniform sampler2D t3;
void main(){vec3 c=texture(t1,U).rgb*2.0;c*=c;vec3 b=texture(t2,U).rgb*2.0;vec3 e=texture(t3,U).rgb*2.0;c+=b*b*0.34+e*e*0.42;
 c*=1.06;c=c*(2.51*c+0.03)/(c*(2.43*c+0.59)+0.14);c=sqrt(clamp(c,0.0,1.0));
 float l=dot(c,vec3(0.3,0.59,0.11));c=mix(vec3(l),c,1.13);
 vec2 q=U-0.5;c*=1.0-dot(q,q)*0.42;c+=(hash(gl_FragCoord.xy)-0.5)/255.0;o=vec4(c,1.0);}";

struct Prog {
    id: c_uint,
    m: c_int,
    w1: c_int,
    w2: c_int,
    s: c_int,
}
unsafe fn program(parts: [&str; 2], frag: &[&str]) -> Prog {
    let id = glCreateProgram();
    for (kind, list) in [(0x8B31, &parts[..]), (0x8B30, frag)] {
        let h = glCreateShader(kind);
        let text = list.concat();
        let (p, n) = (text.as_ptr() as *const c_char, text.len() as c_int);
        glShaderSource(h, 1, &p, &n);
        glCompileShader(h);
        let mut ok = 0;
        glGetShaderiv(h, 0x8B81, &mut ok);
        if ok == 0 {
            let mut b = [0u8; 600];
            glGetShaderInfoLog(h, 599, core::ptr::null_mut(), b.as_mut_ptr());
            __android_log_write(6, c"Hangout".as_ptr(), b.as_ptr() as *const c_char);
        }
        glAttachShader(id, h);
        glDeleteShader(h);
    }
    glLinkProgram(id);
    glUseProgram(id);
    for (i, n) in [c"t1", c"t2", c"t3"].into_iter().enumerate() {
        glUniform1i(glGetUniformLocation(id, n.as_ptr()), i as c_int);
    }
    let u = |n: &core::ffi::CStr| glGetUniformLocation(id, n.as_ptr());
    Prog { id, m: u(c"m"), w1: u(c"w1"), w2: u(c"w2"), s: u(c"s") }
}
unsafe fn upload(buf: c_uint, d: &[Vx], usage: E) {
    glBindBuffer(ARRAY, buf);
    glBufferData(ARRAY, core::mem::size_of_val(d) as isize, d.as_ptr() as *const c_void, usage);
}
unsafe fn show(buf: c_uint, n: c_int) {
    glBindBuffer(ARRAY, buf);
    glVertexAttribPointer(0, 3, 0x1406, 0, 20, core::ptr::null());
    glVertexAttribPointer(1, 4, 0x1401, 1, 20, 12 as *const c_void);
    glVertexAttribPointer(2, 4, 0x1400, 1, 20, 16 as *const c_void);
    glDrawArrays(4, 0, n);
}
unsafe fn texture(f: E, w: c_int, h: c_int, filter: c_int) -> c_uint {
    let mut t = 0;
    glGenTextures(1, &mut t);
    glBindTexture(TEX, t);
    glTexStorage2D(TEX, 1, f, w, h);
    for (k, x) in [(0x2801, filter), (0x2800, filter), (0x2802, 0x812F), (0x2803, 0x812F)] {
        glTexParameteri(TEX, k, x);
    }
    t
}
unsafe fn target(t: c_uint, attach: E) -> c_uint {
    let mut f = 0;
    glGenFramebuffers(1, &mut f);
    glBindFramebuffer(FB, f);
    glFramebufferTexture2D(FB, attach, TEX, t, 0);
    f
}
/// A camera that looks along the sunlight at a round patch of the ground.
fn sunward(c: V3, sun: V3, r: f32) -> M4 {
    let up = if sun.y.abs() > 0.95 { v(0.0, 0.0, 1.0) } else { v(0.0, 1.0, 0.0) };
    let see = look(c + sun * 60.0, c, up);
    let (n, f) = (1.0, 120.0);
    let mut o = [0.0; 16];
    (o[0], o[5], o[10], o[14], o[15]) = (1.0 / r, 1.0 / r, -2.0 / (f - n), -(f + n) / (f - n), 1.0);
    mul(&o, &see)
}

const LIT: usize = 0;
const WATER: usize = 1;
const GLASS: usize = 2;
const FLAT: usize = 3;
const DARK: usize = 4;
const SKY: usize = 5;
const BRIGHT: usize = 6;
const BLUR: usize = 7;
const LAST: usize = 8;

pub struct HomeGl {
    prog: [Prog; 9],
    /// triangle, still, glass, water, moving, air
    buf: [c_uint; 6],
    still: [c_int; 3],
    /// The place that is on the graphics chip now.
    world: Option<u8>,
    lamps: [[f32; 4]; 3],
    shade: [(c_uint, c_uint); 2],
    cast: M4,
    cast_at: V3,
    cast_sun: V3,
    size: (i32, i32),
    made: (i32, i32, i32),
    /// colour, glow 1/4, its blur, glow 1/8, its blur: a picture and its target each
    pics: [(c_uint, c_uint); 5],
    many: (c_uint, [c_uint; 2]),
    body: Mesh,
    air: Mesh,
    sky: Sky,
    eye: (V3, V3),
    centre: V3,
    fov: f32,
    /// How finely it is drawn. Falls by itself on a phone that can't keep up.
    fine: f32,
    slow: (f32, u32),
    last: Option<std::time::Instant>,
}

impl HomeGl {
    pub fn new() -> HomeGl {
        unsafe {
            let p = |vs: &str, fs: &[&str]| {
                let mut f = vec![HEAD];
                f.extend_from_slice(fs);
                program([HEAD, vs], &f)
            };
            let prog = [
                p(BODY_VS, &[LIGHT, TOWN_FS, SOLID_FS]), p(BODY_VS, &[LIGHT, WATER_FS]), p(BODY_VS, &[LIGHT, GLASS_FS]), p(FLAT_VS, &[FLAT_FS]), p(DARK_VS, &[DARK_FS]),
                p(SKY_VS, &[SKY_FS]), p(POST_VS, &[BRIGHT_FS]), p(POST_VS, &[BLUR_FS]), p(POST_VS, &[LAST_FS]),
            ];
            let mut buf = [0; 6];
            glGenBuffers(6, buf.as_mut_ptr());
            let c = |x: f32, y: f32| Vx { p: [x, y, 0.0], c: [255; 4], n: [0; 4] };
            upload(buf[0], &[c(-1.0, -1.0), c(3.0, -1.0), c(-1.0, 3.0)], 0x88E4);
            let mut old = 0;
            glGetIntegerv(0x8CA6, &mut old);
            let shade = [2048, 512].map(|n| {
                let t = texture(0x81A5, n, n, 0x2601);
                glTexParameteri(TEX, 0x884C, 0x884E);
                glTexParameteri(TEX, 0x884D, 0x0203);
                (t, target(t, 0x8D00))
            });
            glBindFramebuffer(FB, old as c_uint);
            let m = [0.0; 16];
            HomeGl {
                prog, buf, still: [0; 3], world: None, lamps: [[0.0; 4]; 3], shade, cast: m, cast_at: v(999.0, 0.0, 0.0), cast_sun: V3::default(), size: (1, 1), made: (0, 0, 0), pics: [(0, 0); 5], many: (0, [0; 2]),
                body: Mesh::new(), air: Mesh::new(), sky: Sky::default(), eye: Default::default(), centre: V3::default(), fov: 1.0, fine: 1.0, slow: (0.0, 0), last: None,
            }
        }
    }
    /// Copies what this frame needs, so the game is free again while the chip draws.
    pub fn build(&mut self, h: &Home, size: (i32, i32), fov: f32) {
        if self.world != Some(h.world.place) {
            self.world = Some(h.world.place);
            self.cast_at = v(999.0, 0.0, 0.0);
            self.lamps = h.world.lamps;
            let w = &h.world;
            for (i, m) in [&w.solid, &w.glass, &w.water].into_iter().enumerate() {
                unsafe { upload(self.buf[1 + i], &m.v, 0x88E4) };
                self.still[i] = m.v.len() as c_int;
            }
        }
        self.size = size;
        self.fov = fov;
        self.sky = h.sky();
        self.eye = h.eye();
        self.centre = h.centre();
        self.body.v.clear();
        h.bodies(&mut self.body);
        self.air.v.clear();
        let f = (self.eye.1 + v(0.0, 0.25, 0.0) - self.eye.0).norm();
        let r = f.cross(v(0.0, 1.0, 0.0)).norm();
        h.air(&mut self.air, r, r.cross(f));
    }
    unsafe fn resize(&mut self) {
        let k = (1080.0 / self.size.0.min(self.size.1) as f32).min(1.0) * 0.8 * self.fine;
        let (w, h) = (((self.size.0 as f32 * k) as i32).max(16), ((self.size.1 as f32 * k) as i32).max(16));
        let many = if self.fine > 0.7 { 4 } else { 2 };
        if self.made == (w, h, many) {
            return;
        }
        if self.made.0 > 0 {
            for (t, f) in self.pics {
                glDeleteTextures(1, &t);
                glDeleteFramebuffers(1, &f);
            }
            glDeleteFramebuffers(1, &self.many.0);
            glDeleteRenderbuffers(2, self.many.1.as_ptr());
        }
        self.made = (w, h, many);
        for (i, d) in [1, 4, 4, 10, 10].into_iter().enumerate() {
            let t = texture(0x8059, (w / d).max(2), (h / d).max(2), 0x2601);
            self.pics[i] = (t, target(t, 0x8CE0));
        }
        let (mut f, mut r) = (0, [0; 2]);
        glGenFramebuffers(1, &mut f);
        glBindFramebuffer(FB, f);
        glGenRenderbuffers(2, r.as_mut_ptr());
        for (id, kind, at) in [(r[0], 0x8059, 0x8CE0), (r[1], 0x81A6, 0x8D00)] {
            glBindRenderbuffer(RB, id);
            glRenderbufferStorageMultisample(RB, many, kind, w, h);
            glFramebufferRenderbuffer(FB, at, RB, id);
        }
        self.many = (f, r);
    }
    unsafe fn with(&self, i: usize, m: &M4, s: &[[f32; 4]; 9]) {
        let p = &self.prog[i];
        glUseProgram(p.id);
        glUniformMatrix4fv(p.m, 1, 0, m.as_ptr());
        glUniform4fv(p.s, 9, s[0].as_ptr());
    }
    unsafe fn pic(&self, unit: u32, t: c_uint) {
        glActiveTexture(0x84C0 + unit);
        glBindTexture(TEX, t);
    }
    fn pace(&mut self) {
        let now = std::time::Instant::now();
        if let Some(l) = self.last.replace(now) {
            let d = (now - l).as_secs_f32();
            if d < 0.25 {
                self.slow.0 += d;
                self.slow.1 += 1;
            }
            if self.slow.1 >= 90 {
                if self.slow.0 / 90.0 > 0.0215 && self.fine > 0.5 {
                    self.fine -= 0.17;
                }
                self.slow = (0.0, 0);
            }
        }
    }
    pub fn paint(&mut self, view: &M4) {
        self.pace();
        unsafe {
            let mut out = 0;
            glGetIntegerv(0x8CA6, &mut out);
            self.resize();
            let (w, h, _) = self.made;
            let k = &self.sky;
            let lamp = 0.10 + 0.55 * k.night + 0.25 * k.rain;
            let v4 = |a: V3, d: f32| [a.x, a.y, a.z, d];
            let c4 = |a: [f32; 3], d: f32| [a[0], a[1], a[2], d];
            let s = [v4(k.sun, k.night), c4(k.sun_col, k.rain), c4(k.zenith, k.wind), c4(k.horizon, k.time), v4(self.eye.0, lamp), v4(self.centre, if self.world.is_some_and(|p| p >= 1) { 1.0 } else { 0.0 }), self.lamps[0], self.lamps[1], self.lamps[2]];
            for i in 0..3 {
                glEnableVertexAttribArray(i);
            }
            glEnable(DEPTH);
            glDepthFunc(0x0203);
            glDepthMask(1);
            glDisable(BLEND);

            // Shadows. The house and garden are only drawn again when you have walked on or the sun has moved.
            glEnable(0x8037);
            glPolygonOffset(2.2, 3.0);
            glDisableVertexAttribArray(1);
            glDisableVertexAttribArray(2);
            if (self.cast_at - self.centre).len() > 5.0 || self.cast_sun.dot(k.sun) < 0.99996 {
                self.cast_at = self.centre;
                self.cast_sun = k.sun;
                self.cast = sunward(self.centre, k.sun, 27.0);
                glBindFramebuffer(FB, self.shade[0].1);
                glViewport(0, 0, 2048, 2048);
                glClear(0x100);
                self.with(DARK, &self.cast, &s);
                show(self.buf[1], self.still[0]);
            }
            let near = sunward(self.centre, k.sun, 7.0);
            upload(self.buf[4], &self.body.v, 0x88E0);
            let moving = self.body.v.len() as c_int;
            glBindFramebuffer(FB, self.shade[1].1);
            glViewport(0, 0, 512, 512);
            glClear(0x100);
            self.with(DARK, &near, &s);
            show(self.buf[4], moving);
            glDisable(0x8037);
            glEnableVertexAttribArray(1);
            glEnableVertexAttribArray(2);

            // The scene.
            glBindFramebuffer(FB, self.many.0);
            glViewport(0, 0, w, h);
            glClearColor(0.0, 0.0, 0.0, 1.0);
            glClear(0x4100);
            self.pic(1, self.shade[1].0);
            self.pic(0, self.shade[0].0);
            for i in [LIT, WATER, GLASS] {
                let p = &self.prog[i];
                glUseProgram(p.id);
                glUniformMatrix4fv(p.w1, 1, 0, self.cast.as_ptr());
                glUniformMatrix4fv(p.w2, 1, 0, near.as_ptr());
            }
            self.with(LIT, view, &s);
            show(self.buf[4], moving);
            show(self.buf[1], self.still[0]);
            let f = (self.eye.1 + v(0.0, 0.25, 0.0) - self.eye.0).norm();
            let r = f.cross(v(0.0, 1.0, 0.0)).norm();
            let u = r.cross(f);
            let ty = (self.fov * 0.5).tan();
            let (r2, u2) = (r * (ty * w as f32 / h as f32), u * ty);
            let rays = [r2.x, r2.y, r2.z, 0.0, u2.x, u2.y, u2.z, 0.0, f.x, f.y, f.z, 0.0, 0.0, 0.0, 0.0, 0.0];
            self.with(SKY, &rays, &s);
            show(self.buf[0], 3);
            glEnable(BLEND);
            glBlendFunc(0x0302, 0x0303);
            self.with(WATER, view, &s);
            show(self.buf[3], self.still[2]);
            glDepthMask(0);
            self.with(GLASS, view, &s);
            show(self.buf[2], self.still[1]);
            if !self.air.v.is_empty() {
                upload(self.buf[5], &self.air.v, 0x88E0);
                self.with(FLAT, view, &s);
                show(self.buf[5], self.air.v.len() as c_int);
            }
            glDepthMask(1);
            glDisable(BLEND);
            glDisable(DEPTH);
            glBindFramebuffer(0x8CA8, self.many.0);
            glBindFramebuffer(0x8CA9, self.pics[0].1);
            glBlitFramebuffer(0, 0, w, h, 0, 0, w, h, 0x4000, 0x2600);
            glInvalidateFramebuffer(0x8CA8, 2, [0x8CE0, 0x8D00].as_ptr());

            // The glow: bright parts made small, blurred twice, and added back.
            let id = [0.0; 16];
            let pass = |p: usize, from: usize, to: usize, d: i32, by: [f32; 2]| {
                let mut q = [[0.0; 4]; 9];
                q[0] = [by[0], by[1], 0.0, 0.0];
                glBindFramebuffer(FB, self.pics[to].1);
                glViewport(0, 0, (w / d).max(2), (h / d).max(2));
                self.pic(0, self.pics[from].0);
                self.with(p, &id, &q);
                show(self.buf[0], 3);
            };
            let (x, y) = (1.0 / w as f32, 1.0 / h as f32);
            pass(BRIGHT, 0, 1, 4, [x, y]);
            pass(BLUR, 1, 2, 4, [x * 4.0, 0.0]);
            pass(BLUR, 2, 1, 4, [0.0, y * 4.0]);
            pass(BLUR, 1, 3, 10, [x * 7.0, 0.0]);
            pass(BLUR, 3, 4, 10, [0.0, y * 10.0]);
            pass(BLUR, 4, 3, 10, [x * 14.0, 0.0]);
            pass(BLUR, 3, 4, 10, [0.0, y * 14.0]);
            glBindFramebuffer(FB, out as c_uint);
            glViewport(0, 0, self.size.0, self.size.1);
            self.pic(2, self.pics[4].0);
            self.pic(1, self.pics[1].0);
            self.pic(0, self.pics[0].0);
            self.with(LAST, &id, &[[0.0; 4]; 9]);
            show(self.buf[0], 3);
        }
    }
}
