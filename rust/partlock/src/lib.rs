//! PartLock Unified Native Library (libpartlock.so)
//! Combines Dom and Sub backend engines and exports unified JNI bridge functions.

pub mod dom_jni;
pub mod sub_jni;

pub use partlock_common as common;
pub use partlock_dom as dom;
pub use partlock_sub as sub;
