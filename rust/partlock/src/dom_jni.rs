use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jlong, jstring};
use jni::JNIEnv;
use partlock_common::crypto::generate_p256_keypair;
use partlock_dom::api_client::ControllerApiClient;
use std::sync::OnceLock;

static RUNTIME: OnceLock<tokio::runtime::Runtime> = OnceLock::new();
static API_CLIENT: OnceLock<ControllerApiClient> = OnceLock::new();

pub fn get_runtime() -> &'static tokio::runtime::Runtime {
    RUNTIME.get_or_init(|| {
        tokio::runtime::Builder::new_multi_thread()
            .enable_all()
            .build()
            .expect("Failed to initialize Tokio runtime for Dom JNI")
    })
}

pub fn get_api_client() -> &'static ControllerApiClient {
    API_CLIENT.get_or_init(ControllerApiClient::new)
}

pub fn jstring_to_string(env: &mut JNIEnv, jstr: JString) -> String {
    if jstr.is_null() {
        return String::new();
    }
    match env.get_string(&jstr) {
        Ok(js) => js.into(),
        Err(_) => String::new(),
    }
}

pub fn string_to_jstring<'a>(env: &mut JNIEnv<'a>, s: &str) -> jstring {
    match env.new_string(s) {
        Ok(js) => js.into_raw(),
        Err(_) => std::ptr::null_mut(),
    }
}

// -------------------------------------------------------------
// Core implementations for Dom JNI functions
// -------------------------------------------------------------

pub fn dom_init(_env: JNIEnv, _class: JClass, _storage_dir: JString) -> jlong {
    1
}

pub fn dom_generate_keypair(mut env: JNIEnv, _class: JClass) -> jstring {
    match generate_p256_keypair() {
        Ok(pair) => match serde_json::to_string(&pair) {
            Ok(json) => string_to_jstring(&mut env, &json),
            Err(e) => string_to_jstring(&mut env, &format!(r#"{{"error":"{}"}}"#, e)),
        },
        Err(e) => string_to_jstring(&mut env, &format!(r#"{{"error":"{}"}}"#, e)),
    }
}

pub fn dom_confirm_pairing(
    mut env: JNIEnv,
    _class: JClass,
    server_url: JString,
    pairing_code: JString,
    controller_pub_key: JString,
    controller_priv_key: JString,
) -> jstring {
    let url = jstring_to_string(&mut env, server_url);
    let code = jstring_to_string(&mut env, pairing_code);
    let pub_k = jstring_to_string(&mut env, controller_pub_key);
    let priv_k = jstring_to_string(&mut env, controller_priv_key);

    let rt = get_runtime();
    let client = get_api_client();

    let result = rt.block_on(async {
        client.confirm_pairing(&url, &code, &pub_k, &priv_k).await
    });

    match result {
        Ok(resp) => match serde_json::to_string(&resp) {
            Ok(json) => string_to_jstring(&mut env, &json),
            Err(e) => string_to_jstring(&mut env, &format!(r#"{{"error":"{}"}}"#, e)),
        },
        Err(e) => string_to_jstring(&mut env, &format!(r#"{{"error":"{}"}}"#, e)),
    }
}

pub fn dom_fetch_devices(
    mut env: JNIEnv,
    _class: JClass,
    server_url: JString,
    auth_token: JString,
) -> jstring {
    let url = jstring_to_string(&mut env, server_url);
    let token = jstring_to_string(&mut env, auth_token);

    let rt = get_runtime();
    let client = get_api_client();

    let result = rt.block_on(async {
        client.fetch_devices(&url, &token).await
    });

    match result {
        Ok(devices) => match serde_json::to_string(&devices) {
            Ok(json) => string_to_jstring(&mut env, &json),
            Err(e) => string_to_jstring(&mut env, &format!(r#"{{"error":"{}"}}"#, e)),
        },
        Err(e) => string_to_jstring(&mut env, &format!(r#"{{"error":"{}"}}"#, e)),
    }
}

pub fn dom_fetch_device(
    mut env: JNIEnv,
    _class: JClass,
    server_url: JString,
    device_id: JString,
    auth_token: JString,
) -> jstring {
    let url = jstring_to_string(&mut env, server_url);
    let id = jstring_to_string(&mut env, device_id);
    let token = jstring_to_string(&mut env, auth_token);

    let rt = get_runtime();
    let client = get_api_client();

    let result = rt.block_on(async {
        client.fetch_device(&url, &id, &token).await
    });

    match result {
        Ok(Some(dev)) => match serde_json::to_string(&dev) {
            Ok(json) => string_to_jstring(&mut env, &json),
            Err(e) => string_to_jstring(&mut env, &format!(r#"{{"error":"{}"}}"#, e)),
        },
        Ok(None) => string_to_jstring(&mut env, "null"),
        Err(e) => string_to_jstring(&mut env, &format!(r#"{{"error":"{}"}}"#, e)),
    }
}

pub fn dom_fetch_app_inventory(
    mut env: JNIEnv,
    _class: JClass,
    server_url: JString,
    device_id: JString,
    auth_token: JString,
) -> jstring {
    let url = jstring_to_string(&mut env, server_url);
    let id = jstring_to_string(&mut env, device_id);
    let token = jstring_to_string(&mut env, auth_token);

    let rt = get_runtime();
    let client = get_api_client();

    let result = rt.block_on(async {
        client.fetch_app_inventory(&url, &id, &token).await
    });

    match result {
        Ok(apps) => match serde_json::to_string(&apps) {
            Ok(json) => string_to_jstring(&mut env, &json),
            Err(e) => string_to_jstring(&mut env, &format!(r#"{{"error":"{}"}}"#, e)),
        },
        Err(e) => string_to_jstring(&mut env, &format!(r#"{{"error":"{}"}}"#, e)),
    }
}

pub fn dom_lock_device(
    mut env: JNIEnv,
    _class: JClass,
    server_url: JString,
    device_id: JString,
    auth_token: JString,
    controller_priv_key: JString,
    duration_ms: jlong,
    allowed_packages_json: JString,
    blocked_packages_json: JString,
) -> jstring {
    let mut url = jstring_to_string(&mut env, server_url);
    if !url.starts_with("http://") && !url.starts_with("https://") {
        url = format!("http://{}", url);
    }
    let id = jstring_to_string(&mut env, device_id);
    let token = jstring_to_string(&mut env, auth_token);
    let priv_key = jstring_to_string(&mut env, controller_priv_key);
    let allowed_str = jstring_to_string(&mut env, allowed_packages_json);
    let blocked_str = jstring_to_string(&mut env, blocked_packages_json);

    let allowed: Vec<String> = serde_json::from_str(&allowed_str).unwrap_or_default();
    let (blocked, mode) = if let Ok(val) = serde_json::from_str::<serde_json::Value>(&blocked_str) {
        if val.is_object() {
            let m = val["mode"]
                .as_str()
                .or_else(|| val["lockdownMode"].as_str())
                .unwrap_or("APPS_LOCKDOWN")
                .to_string();
            let b: Vec<String> = serde_json::from_value(val["blocked"].clone())
                .or_else(|_| serde_json::from_value(val["blockedPackages"].clone()))
                .unwrap_or_default();
            (b, m)
        } else if let Ok(b) = serde_json::from_value::<Vec<String>>(val) {
            (b, "APPS_LOCKDOWN".to_string())
        } else {
            (Vec::new(), "APPS_LOCKDOWN".to_string())
        }
    } else {
        (Vec::new(), "APPS_LOCKDOWN".to_string())
    };

    let rt = get_runtime();
    let client = get_api_client();

    let result = rt.block_on(async {
        client
            .send_lock_command_with_mode(
                &url,
                &id,
                &token,
                &priv_key,
                duration_ms as u64,
                "Study Focus Session",
                &mode,
                &allowed,
                &blocked,
            )
            .await
    });

    match result {
        Ok(resp) => match serde_json::to_string(&resp) {
            Ok(json) => string_to_jstring(&mut env, &json),
            Err(e) => string_to_jstring(&mut env, &format!(r#"{{"error":"{}"}}"#, e)),
        },
        Err(e) => string_to_jstring(&mut env, &format!(r#"{{"error":"{}"}}"#, e)),
    }
}

pub fn dom_unlock_device(
    mut env: JNIEnv,
    _class: JClass,
    server_url: JString,
    device_id: JString,
    auth_token: JString,
    controller_priv_key: JString,
) -> jstring {
    let url = jstring_to_string(&mut env, server_url);
    let id = jstring_to_string(&mut env, device_id);
    let token = jstring_to_string(&mut env, auth_token);
    let priv_key = jstring_to_string(&mut env, controller_priv_key);

    let rt = get_runtime();
    let client = get_api_client();

    let result = rt.block_on(async {
        client
            .send_unlock_command(&url, &id, &token, &priv_key)
            .await
    });

    match result {
        Ok(resp) => match serde_json::to_string(&resp) {
            Ok(json) => string_to_jstring(&mut env, &json),
            Err(e) => string_to_jstring(&mut env, &format!(r#"{{"error":"{}"}}"#, e)),
        },
        Err(e) => string_to_jstring(&mut env, &format!(r#"{{"error":"{}"}}"#, e)),
    }
}

pub fn dom_update_policy(
    mut env: JNIEnv,
    _class: JClass,
    server_url: JString,
    device_id: JString,
    auth_token: JString,
    controller_priv_key: JString,
    allowed_packages_json: JString,
    blocked_packages_json: JString,
) -> jstring {
    let url = jstring_to_string(&mut env, server_url);
    let id = jstring_to_string(&mut env, device_id);
    let token = jstring_to_string(&mut env, auth_token);
    let priv_key = jstring_to_string(&mut env, controller_priv_key);
    let allowed_str = jstring_to_string(&mut env, allowed_packages_json);
    let blocked_str = jstring_to_string(&mut env, blocked_packages_json);

    let allowed: Vec<String> = serde_json::from_str(&allowed_str).unwrap_or_default();
    let blocked: Vec<String> = serde_json::from_str(&blocked_str).unwrap_or_default();

    let rt = get_runtime();
    let client = get_api_client();

    let result = rt.block_on(async {
        client
            .update_policy(&url, &id, &token, &priv_key, &allowed, &blocked)
            .await
    });

    match result {
        Ok(resp) => match serde_json::to_string(&resp) {
            Ok(json) => string_to_jstring(&mut env, &json),
            Err(e) => string_to_jstring(&mut env, &format!(r#"{{"error":"{}"}}"#, e)),
        },
        Err(e) => string_to_jstring(&mut env, &format!(r#"{{"error":"{}"}}"#, e)),
    }
}

pub fn dom_ack_alerts(
    mut env: JNIEnv,
    _class: JClass,
    server_url: JString,
    device_id: JString,
    auth_token: JString,
) -> jboolean {
    let url = jstring_to_string(&mut env, server_url);
    let id = jstring_to_string(&mut env, device_id);
    let token = jstring_to_string(&mut env, auth_token);

    let rt = get_runtime();
    let client = get_api_client();

    let result = rt.block_on(async {
        client.acknowledge_alerts(&url, &id, &token).await
    });

    match result {
        Ok(true) => 1,
        _ => 0,
    }
}

pub fn dom_test_connection(mut env: JNIEnv, _class: JClass, server_url: JString) -> jlong {
    let url = jstring_to_string(&mut env, server_url);
    let rt = get_runtime();
    let client = get_api_client();

    let result = rt.block_on(async { client.test_connection(&url).await });

    match result {
        Ok(latency) => latency as jlong,
        Err(_) => -1,
    }
}

pub fn dom_canonicalize_json(mut env: JNIEnv, _class: JClass, raw_json: JString) -> jstring {
    let raw = jstring_to_string(&mut env, raw_json);
    match serde_json::from_str::<serde_json::Value>(&raw) {
        Ok(v) => {
            let canon = partlock_common::crypto::canonicalize_json(&v);
            string_to_jstring(&mut env, &canon)
        }
        Err(e) => string_to_jstring(&mut env, &format!(r#"{{"error":"{}"}}"#, e)),
    }
}

pub fn dom_sign_payload(
    mut env: JNIEnv,
    _class: JClass,
    canonical_json: JString,
    priv_key: JString,
) -> jstring {
    let canon = jstring_to_string(&mut env, canonical_json);
    let key = jstring_to_string(&mut env, priv_key);
    match partlock_common::crypto::sign_payload_p256(&canon, &key) {
        Ok(sig) => string_to_jstring(&mut env, &sig),
        Err(e) => string_to_jstring(&mut env, &format!(r#"{{"error":"{}"}}"#, e)),
    }
}

pub fn dom_decrypt_gcm(
    mut env: JNIEnv,
    _class: JClass,
    iv_b64: JString,
    cipher_b64: JString,
    tag_b64: JString,
    auth_token: JString,
) -> jstring {
    let iv = jstring_to_string(&mut env, iv_b64);
    let cipher = jstring_to_string(&mut env, cipher_b64);
    let tag = jstring_to_string(&mut env, tag_b64);
    let token = jstring_to_string(&mut env, auth_token);

    match partlock_common::crypto::decrypt_gcm(&iv, &cipher, &tag, &token) {
        Ok(bytes) => match String::from_utf8(bytes) {
            Ok(s) => string_to_jstring(&mut env, &s),
            Err(e) => string_to_jstring(&mut env, &format!(r#"{{"error":"{}"}}"#, e)),
        },
        Err(e) => string_to_jstring(&mut env, &format!(r#"{{"error":"{}"}}"#, e)),
    }
}

// -------------------------------------------------------------
// JNI Export declarations for com.partlock.unified.bridge.NativeUnifiedBridge
// -------------------------------------------------------------

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeInit(
    env: JNIEnv,
    class: JClass,
    storage_dir: JString,
) -> jlong {
    dom_init(env, class, storage_dir)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeGenerateKeyPair(
    env: JNIEnv,
    class: JClass,
) -> jstring {
    dom_generate_keypair(env, class)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeConfirmPairing(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    pairing_code: JString,
    controller_pub_key: JString,
    controller_priv_key: JString,
) -> jstring {
    dom_confirm_pairing(env, class, server_url, pairing_code, controller_pub_key, controller_priv_key)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeFetchDevices(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    auth_token: JString,
) -> jstring {
    dom_fetch_devices(env, class, server_url, auth_token)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeFetchDevice(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    auth_token: JString,
) -> jstring {
    dom_fetch_device(env, class, server_url, device_id, auth_token)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeFetchAppInventory(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    auth_token: JString,
) -> jstring {
    dom_fetch_app_inventory(env, class, server_url, device_id, auth_token)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeLockDevice(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    auth_token: JString,
    controller_priv_key: JString,
    duration_ms: jlong,
    allowed_packages_json: JString,
    blocked_packages_json: JString,
) -> jstring {
    dom_lock_device(
        env,
        class,
        server_url,
        device_id,
        auth_token,
        controller_priv_key,
        duration_ms,
        allowed_packages_json,
        blocked_packages_json,
    )
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeUnlockDevice(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    auth_token: JString,
    controller_priv_key: JString,
) -> jstring {
    dom_unlock_device(env, class, server_url, device_id, auth_token, controller_priv_key)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeUpdatePolicy(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    auth_token: JString,
    controller_priv_key: JString,
    allowed_packages_json: JString,
    blocked_packages_json: JString,
) -> jstring {
    dom_update_policy(
        env,
        class,
        server_url,
        device_id,
        auth_token,
        controller_priv_key,
        allowed_packages_json,
        blocked_packages_json,
    )
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeAckAlerts(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    auth_token: JString,
) -> jboolean {
    dom_ack_alerts(env, class, server_url, device_id, auth_token)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeDomInit(
    env: JNIEnv,
    class: JClass,
    storage_dir: JString,
) -> jlong {
    dom_init(env, class, storage_dir)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeDomGenerateKeyPair(
    env: JNIEnv,
    class: JClass,
) -> jstring {
    dom_generate_keypair(env, class)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeDomConfirmPairing(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    pairing_code: JString,
    controller_pub_key: JString,
    controller_priv_key: JString,
) -> jstring {
    dom_confirm_pairing(env, class, server_url, pairing_code, controller_pub_key, controller_priv_key)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeDomFetchDevices(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    auth_token: JString,
) -> jstring {
    dom_fetch_devices(env, class, server_url, auth_token)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeDomFetchDevice(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    auth_token: JString,
) -> jstring {
    dom_fetch_device(env, class, server_url, device_id, auth_token)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeDomFetchAppInventory(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    auth_token: JString,
) -> jstring {
    dom_fetch_app_inventory(env, class, server_url, device_id, auth_token)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeDomLockDevice(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    auth_token: JString,
    controller_priv_key: JString,
    duration_ms: jlong,
    allowed_packages_json: JString,
    blocked_packages_json: JString,
) -> jstring {
    dom_lock_device(
        env,
        class,
        server_url,
        device_id,
        auth_token,
        controller_priv_key,
        duration_ms,
        allowed_packages_json,
        blocked_packages_json,
    )
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeDomUnlockDevice(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    auth_token: JString,
    controller_priv_key: JString,
) -> jstring {
    dom_unlock_device(env, class, server_url, device_id, auth_token, controller_priv_key)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeDomUpdatePolicy(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    auth_token: JString,
    controller_priv_key: JString,
    allowed_packages_json: JString,
    blocked_packages_json: JString,
) -> jstring {
    dom_update_policy(
        env,
        class,
        server_url,
        device_id,
        auth_token,
        controller_priv_key,
        allowed_packages_json,
        blocked_packages_json,
    )
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeDomAckAlerts(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    auth_token: JString,
) -> jboolean {
    dom_ack_alerts(env, class, server_url, device_id, auth_token)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeDomTestConnection(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
) -> jlong {
    dom_test_connection(env, class, server_url)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeDomCanonicalizeJson(
    env: JNIEnv,
    class: JClass,
    raw_json: JString,
) -> jstring {
    dom_canonicalize_json(env, class, raw_json)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeDomSignPayload(
    env: JNIEnv,
    class: JClass,
    canonical_json: JString,
    priv_key_pkcs8_base64: JString,
) -> jstring {
    dom_sign_payload(env, class, canonical_json, priv_key_pkcs8_base64)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeDomDecryptGcm(
    env: JNIEnv,
    class: JClass,
    iv_base64: JString,
    ciphertext_base64: JString,
    tag_base64: JString,
    auth_token: JString,
) -> jstring {
    dom_decrypt_gcm(env, class, iv_base64, ciphertext_base64, tag_base64, auth_token)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeCanonicalizeJson(
    env: JNIEnv,
    class: JClass,
    raw_json: JString,
) -> jstring {
    dom_canonicalize_json(env, class, raw_json)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeSignPayload(
    env: JNIEnv,
    class: JClass,
    canonical_json: JString,
    priv_key_pkcs8_base64: JString,
) -> jstring {
    dom_sign_payload(env, class, canonical_json, priv_key_pkcs8_base64)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeDecryptGcm(
    env: JNIEnv,
    class: JClass,
    iv_base64: JString,
    ciphertext_base64: JString,
    tag_base64: JString,
    auth_token: JString,
) -> jstring {
    dom_decrypt_gcm(env, class, iv_base64, ciphertext_base64, tag_base64, auth_token)
}

// -------------------------------------------------------------
// Backwards compatibility JNI exports for com.partlock.controller.bridge.NativeControllerBridge
// -------------------------------------------------------------

#[no_mangle]
pub extern "system" fn Java_com_partlock_controller_bridge_NativeControllerBridge_nativeInit(
    env: JNIEnv,
    class: JClass,
    storage_dir: JString,
) -> jlong {
    dom_init(env, class, storage_dir)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_controller_bridge_NativeControllerBridge_nativeGenerateKeyPair(
    env: JNIEnv,
    class: JClass,
) -> jstring {
    dom_generate_keypair(env, class)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_controller_bridge_NativeControllerBridge_nativeConfirmPairing(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    pairing_code: JString,
    controller_pub_key: JString,
    controller_priv_key: JString,
) -> jstring {
    dom_confirm_pairing(env, class, server_url, pairing_code, controller_pub_key, controller_priv_key)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_controller_bridge_NativeControllerBridge_nativeFetchDevices(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    auth_token: JString,
) -> jstring {
    dom_fetch_devices(env, class, server_url, auth_token)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_controller_bridge_NativeControllerBridge_nativeFetchDevice(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    auth_token: JString,
) -> jstring {
    dom_fetch_device(env, class, server_url, device_id, auth_token)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_controller_bridge_NativeControllerBridge_nativeFetchAppInventory(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    auth_token: JString,
) -> jstring {
    dom_fetch_app_inventory(env, class, server_url, device_id, auth_token)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_controller_bridge_NativeControllerBridge_nativeLockDevice(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    auth_token: JString,
    controller_priv_key: JString,
    duration_ms: jlong,
    allowed_packages_json: JString,
    blocked_packages_json: JString,
) -> jstring {
    dom_lock_device(
        env,
        class,
        server_url,
        device_id,
        auth_token,
        controller_priv_key,
        duration_ms,
        allowed_packages_json,
        blocked_packages_json,
    )
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_controller_bridge_NativeControllerBridge_nativeUnlockDevice(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    auth_token: JString,
    controller_priv_key: JString,
) -> jstring {
    dom_unlock_device(env, class, server_url, device_id, auth_token, controller_priv_key)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_controller_bridge_NativeControllerBridge_nativeUpdatePolicy(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    auth_token: JString,
    controller_priv_key: JString,
    allowed_packages_json: JString,
    blocked_packages_json: JString,
) -> jstring {
    dom_update_policy(
        env,
        class,
        server_url,
        device_id,
        auth_token,
        controller_priv_key,
        allowed_packages_json,
        blocked_packages_json,
    )
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_controller_bridge_NativeControllerBridge_nativeAckAlerts(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    auth_token: JString,
) -> jboolean {
    dom_ack_alerts(env, class, server_url, device_id, auth_token)
}

// -------------------------------------------------------------
// JNI Exports for com.partlock.unified.dom.bridge.NativeDomBridge
// -------------------------------------------------------------

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_dom_bridge_NativeDomBridge_nativeInit(
    env: JNIEnv,
    class: JClass,
    storage_dir: JString,
) -> jlong {
    dom_init(env, class, storage_dir)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_dom_bridge_NativeDomBridge_nativeGenerateKeyPair(
    env: JNIEnv,
    class: JClass,
) -> jstring {
    dom_generate_keypair(env, class)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_dom_bridge_NativeDomBridge_nativeConfirmPairing(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    pairing_code: JString,
    controller_pub_key: JString,
    controller_priv_key: JString,
) -> jstring {
    dom_confirm_pairing(env, class, server_url, pairing_code, controller_pub_key, controller_priv_key)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_dom_bridge_NativeDomBridge_nativeFetchDevices(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    auth_token: JString,
) -> jstring {
    dom_fetch_devices(env, class, server_url, auth_token)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_dom_bridge_NativeDomBridge_nativeFetchDevice(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    auth_token: JString,
) -> jstring {
    dom_fetch_device(env, class, server_url, device_id, auth_token)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_dom_bridge_NativeDomBridge_nativeFetchAppInventory(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    auth_token: JString,
) -> jstring {
    dom_fetch_app_inventory(env, class, server_url, device_id, auth_token)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_dom_bridge_NativeDomBridge_nativeLockDevice(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    auth_token: JString,
    controller_priv_key: JString,
    duration_ms: jlong,
    allowed_packages_json: JString,
    blocked_packages_json: JString,
) -> jstring {
    dom_lock_device(
        env,
        class,
        server_url,
        device_id,
        auth_token,
        controller_priv_key,
        duration_ms,
        allowed_packages_json,
        blocked_packages_json,
    )
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_dom_bridge_NativeDomBridge_nativeUnlockDevice(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    auth_token: JString,
    controller_priv_key: JString,
) -> jstring {
    dom_unlock_device(env, class, server_url, device_id, auth_token, controller_priv_key)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_dom_bridge_NativeDomBridge_nativeUpdatePolicy(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    auth_token: JString,
    controller_priv_key: JString,
    allowed_packages_json: JString,
    blocked_packages_json: JString,
) -> jstring {
    dom_update_policy(
        env,
        class,
        server_url,
        device_id,
        auth_token,
        controller_priv_key,
        allowed_packages_json,
        blocked_packages_json,
    )
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_dom_bridge_NativeDomBridge_nativeAckAlerts(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    auth_token: JString,
) -> jboolean {
    dom_ack_alerts(env, class, server_url, device_id, auth_token)
}
