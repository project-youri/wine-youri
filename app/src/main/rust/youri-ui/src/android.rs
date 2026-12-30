//! The way back to the app: RustScreen.request(), asked from whichever thread.
use jni::objects::{JObject, JString, JValue};
use jni::refs::Global;
use jni::{JavaVM, jni_sig, jni_str};
use slint::android::AndroidApp;

pub fn request(app: &AndroidApp, what: &str) -> Result<String, jni::errors::Error> {
    // the pointers of android-activity: the one JVM of the process and a global reference to our activity
    let vm = unsafe { JavaVM::from_raw(app.vm_as_ptr().cast()) };
    vm.attach_current_thread(|env| {
        let pointer = app.activity_as_ptr().cast();
        let activity = unsafe { env.as_cast_raw::<Global<JObject>>(&pointer)? };
        let object: &JObject = activity.as_ref();
        let what = env.new_string(what)?;
        let signature = jni_sig!("(Ljava/lang/String;)Ljava/lang/String;");
        let reply = env.call_method(object, jni_str!("request"), signature, &[JValue::Object(&what)])?.l()?;
        env.cast_local::<JString>(reply)?.try_to_string(env)
    })
}
