//! Tiny fixed-size packing for the state one phone tells the other about itself.
pub struct Wr<'a>(pub &'a mut Vec<u8>);
impl Wr<'_> {
    pub fn u8(&mut self, x: u8) {
        self.0.push(x);
    }
    pub fn u16(&mut self, x: u16) {
        self.0.extend_from_slice(&x.to_be_bytes());
    }
    /// A number between -range and range, in 16 bits.
    pub fn f(&mut self, x: f32, range: f32) {
        self.u16(((x / range).clamp(-1.0, 1.0) * 32_000.0) as i16 as u16);
    }
}
/// Reads back what [Wr] wrote. Past the end it gives zeros, and nothing here can panic on bad input.
pub struct Rd<'a>(pub &'a [u8]);
impl Rd<'_> {
    pub fn u8(&mut self) -> u8 {
        let Some((a, rest)) = self.0.split_first() else { return 0 };
        self.0 = rest;
        *a
    }
    pub fn u16(&mut self) -> u16 {
        (self.u8() as u16) << 8 | self.u8() as u16
    }
    pub fn f(&mut self, range: f32) -> f32 {
        (self.u16() as i16 as f32 / 32_000.0).clamp(-1.0, 1.0) * range
    }
}
