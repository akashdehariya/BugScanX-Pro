mod cidr;
mod dns;
mod port_scan;
mod reverse_ip;
mod scanner;
mod subdomain;
mod tls_common;
mod tls_info;

use jni::objects::{GlobalRef, JClass, JObject, JString, JValue};
use jni::sys::{jboolean, jint, jstring, JNI_FALSE, JNI_TRUE};
use jni::{JNIEnv, JavaVM};
use std::sync::atomic::{AtomicBool, Ordering};
use std::sync::{Arc, OnceLock};
use tokio::runtime::Runtime;
use tokio::sync::watch;

static RUNTIME: OnceLock<Runtime> = OnceLock::new();
static CANCEL_FLAG: OnceLock<Arc<AtomicBool>> = OnceLock::new();
static PAUSE_TX: OnceLock<watch::Sender<bool>> = OnceLock::new();

fn runtime() -> &'static Runtime {
    RUNTIME.get_or_init(|| {
        tls_common::init_crypto();
        tokio::runtime::Builder::new_multi_thread()
            .worker_threads(4)
            .enable_all()
            .build()
            .expect("Failed to start Tokio runtime")
    })
}

fn cancel_flag() -> Arc<AtomicBool> {
    CANCEL_FLAG
        .get_or_init(|| Arc::new(AtomicBool::new(false)))
        .clone()
}

fn pause_channel() -> &'static watch::Sender<bool> {
    PAUSE_TX.get_or_init(|| {
        let (tx, _rx) = watch::channel(false);
        tx
    })
}

fn jstr_to_string(env: &mut JNIEnv, s: JString) -> String {
    env.get_string(&s)
        .map(|js| js.into())
        .unwrap_or_default()
}

fn string_to_jstr(env: &mut JNIEnv, s: &str) -> jstring {
    env.new_string(s)
        .map(|js| js.into_raw())
        .unwrap_or(std::ptr::null_mut())
}

fn emit_result(vm: &JavaVM, cb: &GlobalRef, json: &str) {
    if let Ok(mut env) = vm.attach_current_thread_as_daemon() {
        let _ = env.with_local_frame(8, |env| {
            let jjson = env.new_string(json)?;
            env.call_method(
                cb.as_obj(),
                "onResult",
                "(Ljava/lang/String;)V",
                &[JValue::Object(&jjson)],
            )?;
            Ok::<(), jni::errors::Error>(())
        });
        let _ = env.exception_clear();
    }
}

fn emit_progress(vm: &JavaVM, cb: &GlobalRef, done: usize, total: usize, working: usize, speed: f64) {
    if let Ok(mut env) = vm.attach_current_thread_as_daemon() {
        let _ = env.with_local_frame(4, |env| {
            env.call_method(
                cb.as_obj(),
                "onProgress",
                "(IIID)V",
                &[
                    JValue::Int(done as i32),
                    JValue::Int(total as i32),
                    JValue::Int(working as i32),
                    JValue::Double(speed),
                ],
            )?;
            Ok::<(), jni::errors::Error>(())
        });
        let _ = env.exception_clear();
    }
}

fn emit_done(vm: &JavaVM, cb: &GlobalRef, status: &str) {
    if let Ok(mut env) = vm.attach_current_thread_as_daemon() {
        let _ = env.with_local_frame(8, |env| {
            let js = env.new_string(status)?;
            env.call_method(
                cb.as_obj(),
                "onDone",
                "(Ljava/lang/String;)V",
                &[JValue::Object(&js)],
            )?;
            Ok::<(), jni::errors::Error>(())
        });
        let _ = env.exception_clear();
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bugscanx_pro_engine_NativeEngine_nativeVersion<'a>(
    mut env: JNIEnv<'a>,
    _class: JClass<'a>,
) -> jstring {
    string_to_jstr(&mut env, "Rust Tokio + Rustls 1.0.0")
}

#[no_mangle]
pub extern "system" fn Java_com_bugscanx_pro_engine_NativeEngine_nativeSetDns<'a>(
    mut env: JNIEnv<'a>,
    _class: JClass<'a>,
    dns_json: JString<'a>,
) {
    let raw = jstr_to_string(&mut env, dns_json);
    if let Ok(list) = serde_json::from_str::<Vec<String>>(&raw) {
        dns::set_dns_servers(list);
    }
}

#[no_mangle]
pub extern "system" fn Java_com_bugscanx_pro_engine_NativeEngine_nativeClearDnsCache<'a>(
    _env: JNIEnv<'a>,
    _class: JClass<'a>,
) {
    dns::clear_cache();
}

#[no_mangle]
pub extern "system" fn Java_com_bugscanx_pro_engine_NativeEngine_nativeStop<'a>(
    _env: JNIEnv<'a>,
    _class: JClass<'a>,
) {
    cancel_flag().store(true, Ordering::SeqCst);
    let _ = pause_channel().send(false);
}

#[no_mangle]
pub extern "system" fn Java_com_bugscanx_pro_engine_NativeEngine_nativeSetPaused<'a>(
    _env: JNIEnv<'a>,
    _class: JClass<'a>,
    paused: jboolean,
) {
    let _ = pause_channel().send(paused == JNI_TRUE);
}

#[no_mangle]
pub extern "system" fn Java_com_bugscanx_pro_engine_NativeEngine_nativeStartHostScan<'a>(
    mut env: JNIEnv<'a>,
    _class: JClass<'a>,
    config_json: JString<'a>,
    callback: JObject<'a>,
) {
    let raw = jstr_to_string(&mut env, config_json);
    let Ok(cfg) = serde_json::from_str::<scanner::ScanConfig>(&raw) else {
        if let Ok(vm) = env.get_java_vm() {
            if let Ok(cb) = env.new_global_ref(callback) {
                emit_done(&vm, &cb, "Invalid scan config");
            }
        }
        return;
    };

    let Ok(vm) = env.get_java_vm() else { return };
    let Ok(cb) = env.new_global_ref(callback) else { return };

    let cancel = cancel_flag();
    cancel.store(false, Ordering::SeqCst);
    let ptx = pause_channel();
    let _ = ptx.send(false);
    let prx = ptx.subscribe();

    runtime().spawn(async move {
        let vm_r = &vm;
        let cb_r = &cb;
        scanner::run_host_scan(
            cfg,
            cancel.clone(),
            prx,
            |res| {
                if let Ok(json) = serde_json::to_string(res) {
                    emit_result(vm_r, cb_r, &json);
                }
            },
            |done, total, working, speed| {
                emit_progress(vm_r, cb_r, done, total, working, speed);
            },
        )
        .await;

        let msg = if cancel.load(Ordering::Relaxed) {
            "stopped"
        } else {
            "completed"
        };
        emit_done(vm_r, cb_r, msg);
    });
}

#[no_mangle]
pub extern "system" fn Java_com_bugscanx_pro_engine_NativeEngine_nativeStartPortScan<'a>(
    mut env: JNIEnv<'a>,
    _class: JClass<'a>,
    config_json: JString<'a>,
    callback: JObject<'a>,
) {
    let raw = jstr_to_string(&mut env, config_json);
    let Ok(cfg) = serde_json::from_str::<port_scan::PortScanConfig>(&raw) else {
        return;
    };
    let Ok(vm) = env.get_java_vm() else { return };
    let Ok(cb) = env.new_global_ref(callback) else { return };

    let cancel = cancel_flag();
    cancel.store(false, Ordering::SeqCst);

    runtime().spawn(async move {
        let vm_r = &vm;
        let cb_r = &cb;
        port_scan::run_port_scan(
            cfg,
            cancel.clone(),
            |res| {
                if let Ok(json) = serde_json::to_string(res) {
                    emit_result(vm_r, cb_r, &json);
                }
            },
            |done, total, open, speed| {
                emit_progress(vm_r, cb_r, done, total, open, speed);
            },
        )
        .await;
        let msg = if cancel.load(Ordering::Relaxed) {
            "stopped"
        } else {
            "completed"
        };
        emit_done(vm_r, cb_r, msg);
    });
}

#[no_mangle]
pub extern "system" fn Java_com_bugscanx_pro_engine_NativeEngine_nativeStartSubdomainScan<'a>(
    mut env: JNIEnv<'a>,
    _class: JClass<'a>,
    config_json: JString<'a>,
    callback: JObject<'a>,
) {
    let raw = jstr_to_string(&mut env, config_json);
    let Ok(cfg) = serde_json::from_str::<subdomain::SubdomainConfig>(&raw) else {
        return;
    };
    let Ok(vm) = env.get_java_vm() else { return };
    let Ok(cb) = env.new_global_ref(callback) else { return };

    let cancel = cancel_flag();
    cancel.store(false, Ordering::SeqCst);

    runtime().spawn(async move {
        let vm_r = &vm;
        let cb_r = &cb;
        subdomain::run_subdomain_scan(
            cfg,
            cancel.clone(),
            |res| {
                if let Ok(json) = serde_json::to_string(res) {
                    emit_result(vm_r, cb_r, &json);
                }
            },
            |done, total, found, speed| {
                emit_progress(vm_r, cb_r, done, total, found, speed);
            },
        )
        .await;
        let msg = if cancel.load(Ordering::Relaxed) {
            "stopped"
        } else {
            "completed"
        };
        emit_done(vm_r, cb_r, msg);
    });
}

#[no_mangle]
pub extern "system" fn Java_com_bugscanx_pro_engine_NativeEngine_nativeInspectHost<'a>(
    mut env: JNIEnv<'a>,
    _class: JClass<'a>,
    host: JString<'a>,
    port: jint,
    timeout_ms: jint,
) -> jstring {
    let h = jstr_to_string(&mut env, host);
    let p = (port as u16).max(1);
    let t = (timeout_ms as u64).max(1500);
    let res = runtime().block_on(tls_info::inspect_host(&h, p, t));
    let json = serde_json::to_string(&res).unwrap_or_else(|_| "{}".to_string());
    string_to_jstr(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_bugscanx_pro_engine_NativeEngine_nativeReverseIp<'a>(
    mut env: JNIEnv<'a>,
    _class: JClass<'a>,
    target: JString<'a>,
    timeout_ms: jint,
) -> jstring {
    let t = jstr_to_string(&mut env, target);
    let tmo = (timeout_ms as u64).max(3000);
    let res = runtime().block_on(reverse_ip::lookup(&t, tmo));
    let json = serde_json::to_string(&res).unwrap_or_else(|_| "{}".to_string());
    string_to_jstr(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_bugscanx_pro_engine_NativeEngine_nativeCidrInfo<'a>(
    mut env: JNIEnv<'a>,
    _class: JClass<'a>,
    cidr_str: JString<'a>,
) -> jstring {
    let input = jstr_to_string(&mut env, cidr_str);
    let json = match cidr::cidr_info(&input) {
        Ok(info) => serde_json::to_string(&info).unwrap_or_else(|_| "{}".to_string()),
        Err(e) => serde_json::json!({ "error": e }).to_string(),
    };
    string_to_jstr(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_bugscanx_pro_engine_NativeEngine_nativeExpandCidr<'a>(
    mut env: JNIEnv<'a>,
    _class: JClass<'a>,
    cidr_str: JString<'a>,
    max_ips: jint,
) -> jstring {
    let input = jstr_to_string(&mut env, cidr_str);
    let max = (max_ips.max(1) as usize).min(65536);
    let json = match cidr::expand_cidr(&input, max) {
        Ok(ips) => serde_json::to_string(&ips).unwrap_or_else(|_| "[]".to_string()),
        Err(e) => serde_json::json!({ "error": e }).to_string(),
    };
    string_to_jstr(&mut env, &json)
}

#[no_mangle]
pub extern "system" fn Java_com_bugscanx_pro_engine_NativeEngine_nativeIsRunning<'a>(
    _env: JNIEnv<'a>,
    _class: JClass<'a>,
) -> jboolean {
    JNI_FALSE
}
