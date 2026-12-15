# Third party notices for the torrent engine

`libtorrent_spike.so` is built from this crate (`torrent-spike`) and the
vendored crates below (see `[patch.crates-io]` in `Cargo.toml`). The app
license (AGPL-3.0, repo root) is separate from these.

| Crate | Version | License |
|---|---|---|
| `librqbit` | 9.1.0 (`vendor/librqbit`) | Apache-2.0 |
| `librqbit-core` | 9.1.0 (`vendor/librqbit-core`) | Apache-2.0 |
| `librqbit-sha1-wrapper` | 9.1.0 (`vendor/librqbit-sha1-wrapper`) | Apache-2.0 |
| `rustls-platform-verifier` | 0.7.1 (`vendor/rustls-platform-verifier`) | MIT OR Apache-2.0 |

Each vendored copy carries its own `Cargo.toml`; the Apache-2.0 license text
is at `vendor/<crate>/LICENSE-APACHE` (and `LICENSE-MIT` / `LICENSE-APACHE` for
`rustls-platform-verifier`). Apache-2.0 text: https://www.apache.org/licenses/LICENSE-2.0

Vendored patches, relative to the crates.io releases:

- `librqbit-sha1-wrapper` is a local pure Rust shim over the `sha1`/`sha2`
  crates. It replaces the `openssl`/`aws-lc` backends, so the engine builds
  with a plain Termux/NDK clang and no C crypto build. `librqbit` compiles
  for `aarch64-linux-android` on device with this shim.
- `librqbit` / `librqbit-core` are pinned to 9.1.0 via the path patches; no
  other source changes are intended. `Cargo.toml.orig` next to each vendored
  copy is the crates.io manifest cargo normalized from.
- `rustls-platform-verifier` is vendored at 0.7.1 so its Android JNI init
  links into the cdylib; HTTPS tracker support depends on it.

Rebuild with `./build-so.sh` in this directory (honours `ANDROID_NDK`,
`TERMUX_PREFIX`, `CARGO_BUILD_JOBS` and LLVM tool overrides).
