// AGPL-3.0-only. Synchronous offline JNI bridge. No references survive the call.
#include <jni.h>
#include <stdint.h>
#include <stddef.h>
#include <stdlib.h>
#if defined(__aarch64__)
#include <sys/auxv.h>
#endif

typedef int (*Infer)(uint8_t,const float*,size_t,float*,size_t);
extern int city_review(const uint8_t*,size_t,uint8_t*,size_t,Infer);
extern void city_release(void);
static _Thread_local JNIEnv *env;
static _Thread_local jobject policy;
static _Thread_local jmethodID run;

static int forward(uint8_t players,const float *x,size_t n,float *y,size_t k){
    JNIEnv *e=env;
    if(!e || !policy || !run || n>35000 || k!=(players==3?44:46) || (*e)->ExceptionCheck(e))return -1;
    jfloatArray in=(*e)->NewFloatArray(e,(jsize)n);
    if(!in)return -1;
    (*e)->SetFloatArrayRegion(e,in,0,(jsize)n,x);
    if((*e)->ExceptionCheck(e))return -1;
    jfloatArray out=(jfloatArray)(*e)->CallObjectMethod(e,policy,run,in);
    (*e)->DeleteLocalRef(e,in);
    if((*e)->ExceptionCheck(e) || !out || (*e)->GetArrayLength(e,out)!=(jsize)k)return -1;
    (*e)->GetFloatArrayRegion(e,out,0,(jsize)k,y);
    (*e)->DeleteLocalRef(e,out);
    return (*e)->ExceptionCheck(e)?-1:0;
}
// This translation unit is compiled for baseline ARMv8. Check before entering Rust.
static int supported(void){
#if defined(__aarch64__)
    const unsigned long required=(1UL<<9)|(1UL<<10);
    return (getauxval(AT_HWCAP)&required)==required;
#else
    return 1;
#endif
}
JNIEXPORT void JNICALL Java_dev_riichistyle_manager_MortalReview_clear(JNIEnv *e,jclass cls){
    if(supported() && !env)city_release();
}
JNIEXPORT jbyteArray JNICALL Java_dev_riichistyle_manager_MortalReview_evaluate(JNIEnv *e,jclass cls,jbyteArray data,jobject model){
    if(!supported()){
        (*e)->ThrowNew(e,(*e)->FindClass(e,"java/io/IOException"),"ARM64 FP16 unavailable");return NULL;
    }
    if(!data || env)return NULL;
    jsize n=(*e)->GetArrayLength(e,data);
    if(n<1 || n>1048576)return NULL;
    if(model){
        jclass c=(*e)->GetObjectClass(e,model);
        if(!c)return NULL;
        run=(*e)->GetMethodID(e,c,"run","([F)[F");
        if(!run)return NULL;
    }
    jbyte *bytes=(*e)->GetByteArrayElements(e,data,NULL);
    if(!bytes)return NULL;
    uint8_t output[4096];
    env=e;policy=model;
    int len=city_review((uint8_t*)bytes,(size_t)n,output,sizeof(output),forward);
    env=NULL;policy=NULL;run=NULL;
    (*e)->ReleaseByteArrayElements(e,data,bytes,JNI_ABORT);
    if((*e)->ExceptionCheck(e) || len<=0 || len>(int)sizeof(output))return NULL;
    jbyteArray result=(*e)->NewByteArray(e,len);
    if(result)(*e)->SetByteArrayRegion(e,result,0,len,(jbyte*)output);
    return result;
}
