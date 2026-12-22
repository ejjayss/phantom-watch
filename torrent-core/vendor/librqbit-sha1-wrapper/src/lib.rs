use sha1::Digest as _;
use sha2::Digest as _;

pub trait ISha1 {
    fn new() -> Self;
    fn update(&mut self, buf: &[u8]);
    fn finish(self) -> [u8; 20];
}

pub trait ISha256 {
    fn new() -> Self;
    fn update(&mut self, buf: &[u8]);
    fn finish(self) -> [u8; 32];
    fn finish_id32(self) -> [u8; 32]
    where
        Self: Sized,
    {
        self.finish()
    }
}

assert_cfg::exactly_one! {
    feature = "sha1-crypto-hash",
    feature = "sha1-ring",
}

pub struct Sha1Impl(sha1::Sha1);
impl ISha1 for Sha1Impl {
    fn new() -> Self {
        Self(sha1::Sha1::new())
    }
    fn update(&mut self, buf: &[u8]) {
        sha1::Digest::update(&mut self.0, buf);
    }
    fn finish(self) -> [u8; 20] {
        self.0.finalize().into()
    }
}

pub struct Sha256Impl(sha2::Sha256);
impl ISha256 for Sha256Impl {
    fn new() -> Self {
        Self(sha2::Sha256::new())
    }
    fn update(&mut self, buf: &[u8]) {
        sha2::Digest::update(&mut self.0, buf);
    }
    fn finish(self) -> [u8; 32] {
        self.0.finalize().into()
    }
}

pub type Sha1 = Sha1Impl;
pub type Sha256 = Sha256Impl;
