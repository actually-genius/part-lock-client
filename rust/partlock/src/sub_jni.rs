use crate::dom_jni::{get_runtime, jstring_to_string, string_to_jstring};
use jni::objects::{JClass, JString};
use jni::sys::{jboolean, jlong, jstring};
use jni::JNIEnv;
use partlock_common::crypto::encrypt_gcm;
use partlock_sub::api_client::ClientApiClient;
use partlock_sub::sync_engine::SubSyncEngine;
use std::sync::OnceLock;

static SUB_API_CLIENT: OnceLock<ClientApiClient> = OnceLock::new();

fn get_sub_api_client() -> &'static ClientApiClient {
    SUB_API_CLIENT.get_or_init(ClientApiClient::new)
}

// -------------------------------------------------------------
// Core implementations for Sub JNI functions
// -------------------------------------------------------------

pub fn sub_test_connection(mut env: JNIEnv, _class: JClass, server_url: JString) -> jlong {
    let url = jstring_to_string(&mut env, server_url);
    let rt = get_runtime();
    let client = get_sub_api_client();

    let result = rt.block_on(async { client.test_connection(&url).await });

    match result {
        Ok(latency) => latency as jlong,
        Err(_) => -1,
    }
}

pub fn sub_init_pairing(
    mut env: JNIEnv,
    _class: JClass,
    server_url: JString,
    device_id: JString,
    device_name: JString,
    client_pub_key: JString,
) -> jstring {
    let url = jstring_to_string(&mut env, server_url);
    let dev_id = jstring_to_string(&mut env, device_id);
    let dev_name = jstring_to_string(&mut env, device_name);
    let pub_key = jstring_to_string(&mut env, client_pub_key);

    let rt = get_runtime();
    let client = get_sub_api_client();

    let result = rt.block_on(async {
        client
            .init_pairing(
                &url,
                &dev_id,
                &dev_name,
                if pub_key.is_empty() {
                    None
                } else {
                    Some(&pub_key)
                },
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

pub fn sub_compute_inventory_hash(mut env: JNIEnv, _class: JClass, apps_json: JString) -> jstring {
    let json_str = jstring_to_string(&mut env, apps_json);
    match SubSyncEngine::compute_hash_from_json(&json_str) {
        Ok(hash) => string_to_jstring(&mut env, &hash),
        Err(e) => string_to_jstring(&mut env, &format!(r#"{{"error":"{}"}}"#, e)),
    }
}

pub fn sub_encrypt_app_inventory(
    mut env: JNIEnv,
    _class: JClass,
    auth_token: JString,
    apps_json: JString,
) -> jstring {
    let token = jstring_to_string(&mut env, auth_token);
    let raw = jstring_to_string(&mut env, apps_json);

    match encrypt_gcm(raw.as_bytes(), &token) {
        Ok(enc) => match serde_json::to_string(&enc) {
            Ok(json_res) => string_to_jstring(&mut env, &json_res),
            Err(e) => string_to_jstring(&mut env, &format!(r#"{{"error":"{}"}}"#, e)),
        },
        Err(e) => string_to_jstring(&mut env, &format!(r#"{{"error":"{}"}}"#, e)),
    }
}

pub fn sub_upload_app_inventory(
    mut env: JNIEnv,
    _class: JClass,
    server_url: JString,
    device_id: JString,
    client_token: JString,
    payload_json: JString,
) -> jboolean {
    let mut url = jstring_to_string(&mut env, server_url);
    if !url.starts_with("http://") && !url.starts_with("https://") {
        url = format!("http://{}", url);
    }
    let id = jstring_to_string(&mut env, device_id);
    let token = jstring_to_string(&mut env, client_token);
    let payload_str = jstring_to_string(&mut env, payload_json);

    let rt = get_runtime();
    let full_url = format!("{}/api/devices/{}/apps", url.trim_end_matches('/'), id);

    let result = rt.block_on(async {
        let client = reqwest::Client::new();
        let resp = client
            .post(&full_url)
            .bearer_auth(&token)
            .header("X-Client-Token", &token)
            .header("Content-Type", "application/json")
            .body(payload_str)
            .send()
            .await;
        match resp {
            Ok(r) => r.status().is_success(),
            Err(_) => false,
        }
    });

    if result {
        1
    } else {
        0
    }
}

pub fn sub_sync_device_state(
    mut env: JNIEnv,
    _class: JClass,
    server_url: JString,
    device_id: JString,
    client_token: JString,
) -> jstring {
    let mut url = jstring_to_string(&mut env, server_url);
    if !url.starts_with("http://") && !url.starts_with("https://") {
        url = format!("http://{}", url);
    }
    let id = jstring_to_string(&mut env, device_id);
    let token = jstring_to_string(&mut env, client_token);

    let rt = get_runtime();
    let full_url = format!("{}/api/devices/{}", url.trim_end_matches('/'), id);

    let result = rt.block_on(async {
        let client = reqwest::Client::new();
        let resp = client
            .get(&full_url)
            .bearer_auth(&token)
            .header("X-Client-Token", &token)
            .send()
            .await;
        match resp {
            Ok(r) => {
                if r.status().is_success() {
                    r.text().await.unwrap_or_else(|_| "{}".to_string())
                } else if r.status().as_u16() == 404 {
                    "null".to_string()
                } else {
                    format!(r#"{{"error":"HTTP {}"}}"#, r.status().as_u16())
                }
            }
            Err(e) => format!(r#"{{"error":"{}"}}"#, e),
        }
    });

    string_to_jstring(&mut env, &result)
}

pub fn sub_report_alert(
    mut env: JNIEnv,
    _class: JClass,
    server_url: JString,
    device_id: JString,
    client_token: JString,
    alert_type: JString,
    details: JString,
) -> jboolean {
    let url = jstring_to_string(&mut env, server_url);
    let id = jstring_to_string(&mut env, device_id);
    let token = jstring_to_string(&mut env, client_token);
    let a_type = jstring_to_string(&mut env, alert_type);
    let d_details = jstring_to_string(&mut env, details);

    let rt = get_runtime();
    let client = get_sub_api_client();

    let result = rt.block_on(async {
        client
            .report_tamper_alert(&url, &id, &token, &a_type, &d_details)
            .await
    });

    match result {
        Ok(_) => 1,
        Err(_) => 0,
    }
}

pub fn sub_disconnect(
    mut env: JNIEnv,
    _class: JClass,
    server_url: JString,
    device_id: JString,
    token: JString,
) -> jboolean {
    let url = jstring_to_string(&mut env, server_url);
    let id = jstring_to_string(&mut env, device_id);
    let tok = jstring_to_string(&mut env, token);

    let rt = get_runtime();
    let client = get_sub_api_client();

    let result = rt.block_on(async { client.disconnect_and_wipe(&url, &id, &tok).await });

    match result {
        Ok(true) => 1,
        _ => 0,
    }
}

pub fn sub_init(
    _env: JNIEnv,
    _class: JClass,
    _storage_dir: JString,
    _server_url: JString,
    _device_id: JString,
) -> jlong {
    1
}

pub fn sub_clamp_lock_duration(_env: JNIEnv, _class: JClass, duration_ms: jlong) -> jlong {
    if duration_ms < 0 {
        return 0;
    }
    partlock_sub::failsafe::clamp_lock_duration(duration_ms as u64) as jlong
}

// -------------------------------------------------------------
// JNI Export declarations for com.partlock.unified.bridge.NativeUnifiedBridge
// -------------------------------------------------------------

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeTestConnection(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
) -> jlong {
    sub_test_connection(env, class, server_url)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeInitPairing(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    device_name: JString,
    client_pub_key: JString,
) -> jstring {
    sub_init_pairing(env, class, server_url, device_id, device_name, client_pub_key)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeComputeInventoryHash(
    env: JNIEnv,
    class: JClass,
    apps_json: JString,
) -> jstring {
    sub_compute_inventory_hash(env, class, apps_json)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeEncryptAppInventory(
    env: JNIEnv,
    class: JClass,
    auth_token: JString,
    apps_json: JString,
) -> jstring {
    sub_encrypt_app_inventory(env, class, auth_token, apps_json)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeUploadAppInventory(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    client_token: JString,
    payload_json: JString,
) -> jboolean {
    sub_upload_app_inventory(env, class, server_url, device_id, client_token, payload_json)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeReportAlert(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    client_token: JString,
    alert_type: JString,
    details: JString,
) -> jboolean {
    sub_report_alert(env, class, server_url, device_id, client_token, alert_type, details)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeDisconnect(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    token: JString,
) -> jboolean {
    sub_disconnect(env, class, server_url, device_id, token)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeSubInit(
    env: JNIEnv,
    class: JClass,
    storage_dir: JString,
    server_url: JString,
    device_id: JString,
) -> jlong {
    sub_init(env, class, storage_dir, server_url, device_id)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeSubTestConnection(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
) -> jlong {
    sub_test_connection(env, class, server_url)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeSubInitPairing(
    mut env: JNIEnv,
    _class: JClass,
    server_url: JString,
    device_id: JString,
    device_name: JString,
) -> jstring {
    let url = jstring_to_string(&mut env, server_url);
    let dev_id = jstring_to_string(&mut env, device_id);
    let dev_name = jstring_to_string(&mut env, device_name);

    let rt = get_runtime();
    let client = get_sub_api_client();

    let result = rt.block_on(async {
        client.init_pairing(&url, &dev_id, &dev_name, None).await
    });

    match result {
        Ok(resp) => match serde_json::to_string(&resp) {
            Ok(json) => string_to_jstring(&mut env, &json),
            Err(e) => string_to_jstring(&mut env, &format!(r#"{{"error":"{}"}}"#, e)),
        },
        Err(e) => string_to_jstring(&mut env, &format!(r#"{{"error":"{}"}}"#, e)),
    }
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeSubInitPairingWithKey(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    device_name: JString,
    client_pub_key: JString,
) -> jstring {
    sub_init_pairing(env, class, server_url, device_id, device_name, client_pub_key)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeSubComputeInventoryHash(
    env: JNIEnv,
    class: JClass,
    apps_json: JString,
) -> jstring {
    sub_compute_inventory_hash(env, class, apps_json)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeSubEncryptAppInventory(
    env: JNIEnv,
    class: JClass,
    auth_token: JString,
    apps_json: JString,
) -> jstring {
    sub_encrypt_app_inventory(env, class, auth_token, apps_json)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeSubUploadAppInventory(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    client_token: JString,
    payload_json: JString,
) -> jboolean {
    sub_upload_app_inventory(env, class, server_url, device_id, client_token, payload_json)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeSubSyncDeviceState(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    client_token: JString,
) -> jstring {
    sub_sync_device_state(env, class, server_url, device_id, client_token)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeSubReportAlert(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    client_token: JString,
    alert_type: JString,
    details: JString,
) -> jboolean {
    sub_report_alert(env, class, server_url, device_id, client_token, alert_type, details)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeSubDisconnect(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    token: JString,
) -> jboolean {
    sub_disconnect(env, class, server_url, device_id, token)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeSubClampLockDuration(
    env: JNIEnv,
    class: JClass,
    duration_ms: jlong,
) -> jlong {
    sub_clamp_lock_duration(env, class, duration_ms)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_bridge_NativeUnifiedBridge_nativeClampLockDuration(
    env: JNIEnv,
    class: JClass,
    duration_ms: jlong,
) -> jlong {
    sub_clamp_lock_duration(env, class, duration_ms)
}

// -------------------------------------------------------------
// Backwards compatibility JNI exports for com.partlock.client.bridge.NativeClientBridge
// -------------------------------------------------------------

#[no_mangle]
pub extern "system" fn Java_com_partlock_client_bridge_NativeClientBridge_nativeTestConnection(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
) -> jlong {
    sub_test_connection(env, class, server_url)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_client_bridge_NativeClientBridge_nativeInitPairing(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    device_name: JString,
    client_pub_key: JString,
) -> jstring {
    sub_init_pairing(env, class, server_url, device_id, device_name, client_pub_key)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_client_bridge_NativeClientBridge_nativeComputeInventoryHash(
    env: JNIEnv,
    class: JClass,
    apps_json: JString,
) -> jstring {
    sub_compute_inventory_hash(env, class, apps_json)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_client_bridge_NativeClientBridge_nativeEncryptAppInventory(
    env: JNIEnv,
    class: JClass,
    auth_token: JString,
    apps_json: JString,
) -> jstring {
    sub_encrypt_app_inventory(env, class, auth_token, apps_json)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_client_bridge_NativeClientBridge_nativeUploadAppInventory(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    client_token: JString,
    payload_json: JString,
) -> jboolean {
    sub_upload_app_inventory(env, class, server_url, device_id, client_token, payload_json)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_client_bridge_NativeClientBridge_nativeReportAlert(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    client_token: JString,
    alert_type: JString,
    details: JString,
) -> jboolean {
    sub_report_alert(env, class, server_url, device_id, client_token, alert_type, details)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_client_bridge_NativeClientBridge_nativeDisconnect(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    token: JString,
) -> jboolean {
    sub_disconnect(env, class, server_url, device_id, token)
}

// -------------------------------------------------------------
// JNI Exports for com.partlock.unified.sub.bridge.NativeSubBridge
// -------------------------------------------------------------

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_sub_bridge_NativeSubBridge_nativeTestConnection(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
) -> jlong {
    sub_test_connection(env, class, server_url)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_sub_bridge_NativeSubBridge_nativeInitPairing(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    device_name: JString,
    client_pub_key: JString,
) -> jstring {
    sub_init_pairing(env, class, server_url, device_id, device_name, client_pub_key)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_sub_bridge_NativeSubBridge_nativeComputeInventoryHash(
    env: JNIEnv,
    class: JClass,
    apps_json: JString,
) -> jstring {
    sub_compute_inventory_hash(env, class, apps_json)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_sub_bridge_NativeSubBridge_nativeEncryptAppInventory(
    env: JNIEnv,
    class: JClass,
    auth_token: JString,
    apps_json: JString,
) -> jstring {
    sub_encrypt_app_inventory(env, class, auth_token, apps_json)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_sub_bridge_NativeSubBridge_nativeUploadAppInventory(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    client_token: JString,
    payload_json: JString,
) -> jboolean {
    sub_upload_app_inventory(env, class, server_url, device_id, client_token, payload_json)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_sub_bridge_NativeSubBridge_nativeReportAlert(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    client_token: JString,
    alert_type: JString,
    details: JString,
) -> jboolean {
    sub_report_alert(env, class, server_url, device_id, client_token, alert_type, details)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_sub_bridge_NativeSubBridge_nativeDisconnect(
    env: JNIEnv,
    class: JClass,
    server_url: JString,
    device_id: JString,
    token: JString,
) -> jboolean {
    sub_disconnect(env, class, server_url, device_id, token)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_unified_sub_bridge_NativeSubBridge_nativeClampLockDuration(
    env: JNIEnv,
    class: JClass,
    duration_ms: jlong,
) -> jlong {
    sub_clamp_lock_duration(env, class, duration_ms)
}

#[no_mangle]
pub extern "system" fn Java_com_partlock_client_bridge_NativeClientBridge_nativeClampLockDuration(
    env: JNIEnv,
    class: JClass,
    duration_ms: jlong,
) -> jlong {
    sub_clamp_lock_duration(env, class, duration_ms)
}
