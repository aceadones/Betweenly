//! Sealing for the live game link.
//!
//! The room and its key come from the pair's own session key, so there is nothing to exchange and the
//! relay learns only that two connections share a random-looking room.
//!
//! Each connection picks a random 16-byte tag and says it in a sealed hello. After that every packet is
//! XChaCha20-Poly1305 with nonce = sender's tag + a counter, and the *receiver's* tag as extra data, so
//! a packet from an earlier game, a repeated one, or one bounced back to its sender never opens.
use crate::Error;
use chacha20poly1305::aead::{Aead, KeyInit, Payload};
use chacha20poly1305::{XChaCha20Poly1305, XNonce};
use hkdf::Hkdf;
use sha2::Sha256;

const HELLO: &[u8] = b"betweenly-live-hello";
const HELLO_LEN: usize = 1 + 16 + 16;

pub struct Live {
    key: [u8; 32],
    pub room: [u8; 16],
    mine: [u8; 16],
    theirs: Option<[u8; 16]>,
    sent: u64,
    seen: u64,
}

fn nonce(tag: &[u8; 16], n: u64) -> [u8; 24] {
    let mut o = [0u8; 24];
    o[..16].copy_from_slice(tag);
    o[16..].copy_from_slice(&n.to_be_bytes());
    o
}

impl Live {
    /// `session_key` is the first 32 bytes of the stored session.
    pub fn new(session_key: &[u8], game: u8) -> Result<Live, Error> {
        let hk = Hkdf::<Sha256>::new(Some(b"betweenly-live-v1"), session_key);
        let (mut key, mut room, mut mine) = ([0u8; 32], [0u8; 16], [0u8; 16]);
        hk.expand(&[b'k', game], &mut key).map_err(|_| Error::Crypto)?;
        hk.expand(&[b'r', game], &mut room).map_err(|_| Error::Crypto)?;
        getrandom::getrandom(&mut mine).map_err(|_| Error::Random)?;
        Ok(Live { key, room, mine, theirs: None, sent: 0, seen: 0 })
    }
    fn cipher(&self) -> XChaCha20Poly1305 {
        XChaCha20Poly1305::new((&self.key).into())
    }
    /// "I am here", with my tag. Counter 0 is kept for this one message.
    pub fn hello(&self) -> Result<Vec<u8>, Error> {
        let proof = self.cipher().encrypt(XNonce::from_slice(&nonce(&self.mine, 0)), Payload { msg: b"", aad: HELLO }).map_err(|_| Error::Crypto)?;
        let mut o = vec![0u8];
        o.extend_from_slice(&self.mine);
        o.extend_from_slice(&proof);
        Ok(o)
    }
    pub fn ready(&self) -> bool {
        self.theirs.is_some()
    }
    /// 0 or 1, different on the two phones.
    pub fn side(&self) -> usize {
        (self.theirs.is_some_and(|t| self.mine > t)) as usize
    }
    /// The level seed, the same on both phones.
    pub fn seed(&self) -> u32 {
        let t = self.theirs.unwrap_or_default();
        (0..16).fold(0u32, |a, i| a.rotate_left(5) ^ (self.mine[i] ^ t[i]) as u32) | 1
    }
    pub fn seal(&mut self, plain: &[u8]) -> Result<Vec<u8>, Error> {
        let aad = self.theirs.ok_or(Error::Crypto)?;
        self.sent += 1;
        let ct = self.cipher().encrypt(XNonce::from_slice(&nonce(&self.mine, self.sent)), Payload { msg: plain, aad: &aad }).map_err(|_| Error::Crypto)?;
        let mut o = vec![1u8];
        o.extend_from_slice(&self.sent.to_be_bytes());
        o.extend_from_slice(&ct);
        Ok(o)
    }
    /// Some(bytes) for a game packet. None for a hello or anything that does not belong here.
    /// The flag says whether a new partner connection just appeared.
    pub fn open(&mut self, data: &[u8]) -> (bool, Option<Vec<u8>>) {
        match data.first() {
            Some(0) if data.len() == HELLO_LEN => {
                let mut tag = [0u8; 16];
                tag.copy_from_slice(&data[1..17]);
                if tag == self.mine || self.theirs == Some(tag) {
                    return (false, None);
                }
                let ok = self.cipher().decrypt(XNonce::from_slice(&nonce(&tag, 0)), Payload { msg: &data[17..], aad: HELLO }).is_ok();
                if ok {
                    self.theirs = Some(tag);
                    self.seen = 0;
                }
                (ok, None)
            }
            Some(1) if data.len() > 9 + 16 => {
                let Some(tag) = self.theirs else { return (false, None) };
                let n = u64::from_be_bytes(data[1..9].try_into().unwrap_or_default());
                if n <= self.seen {
                    return (false, None);
                }
                match self.cipher().decrypt(XNonce::from_slice(&nonce(&tag, n)), Payload { msg: &data[9..], aad: &self.mine }) {
                    Ok(p) => {
                        self.seen = n;
                        (false, Some(p))
                    }
                    Err(_) => (false, None),
                }
            }
            _ => (false, None),
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn pair() -> (Live, Live) {
        let mut a = Live::new(&[7; 32], 2).unwrap();
        let mut b = Live::new(&[7; 32], 2).unwrap();
        assert!(b.open(&a.hello().unwrap()).0);
        assert!(a.open(&b.hello().unwrap()).0);
        (a, b)
    }
    #[test]
    fn two_phones_meet() {
        let (mut a, mut b) = pair();
        assert_eq!(a.room, b.room);
        assert_eq!(a.seed(), b.seed());
        assert_ne!(a.side(), b.side());
        let m = a.seal(b"left").unwrap();
        assert_eq!(b.open(&m).1.as_deref(), Some(&b"left"[..]));
        assert_eq!(b.open(&m).1, None, "a repeat must not open");
        assert_eq!(a.open(&m).1, None, "a bounced packet must not open");
    }
    #[test]
    fn strangers_and_old_games_stay_out() {
        let (mut a, mut b) = pair();
        let old = a.seal(b"old").unwrap();
        // b starts over: a new tag, so nothing sealed for the earlier connection opens.
        let mut b2 = Live::new(&[7; 32], 2).unwrap();
        b2.open(&a.hello().unwrap());
        assert_eq!(b2.open(&old).1, None);
        let mut other = Live::new(&[8; 32], 2).unwrap();
        assert_ne!(other.room, a.room);
        assert!(!other.open(&a.hello().unwrap()).0);
        assert_ne!(Live::new(&[7; 32], 3).unwrap().room, a.room);
        let mut bad = a.seal(b"x").unwrap();
        *bad.last_mut().unwrap() ^= 1;
        assert_eq!(b.open(&bad).1, None);
        for n in 0..80 {
            b.open(&vec![(n % 3) as u8; n]);
        }
    }
}
