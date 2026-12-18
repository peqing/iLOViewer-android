#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""iLOViewer 安卓版构建脚本：aapt2 -> javac -> d8 -> zipalign -> apksigner。"""
import glob
import os
import shutil
import subprocess
import sys
import zipfile

ROOT = os.path.dirname(os.path.abspath(__file__))
TOOLS = os.path.join(ROOT, "tools")
JDK_BIN = os.path.join(TOOLS, "jdk-17.0.21.1+2", "bin")
BUILD_TOOLS = os.path.join(TOOLS, "android-14")
ANDROID_JAR = os.path.join(TOOLS, "android-34-ext12", "android.jar")
APP = os.path.join(ROOT, "app")
BUILD = os.path.join(ROOT, "build")
DIST = os.path.join(ROOT, "dist")

AAPT2 = os.path.join(BUILD_TOOLS, "aapt2.exe")
ZIPALIGN = os.path.join(BUILD_TOOLS, "zipalign.exe")
D8_JAR = os.path.join(BUILD_TOOLS, "lib", "d8.jar")
APKSIGNER_JAR = os.path.join(BUILD_TOOLS, "lib", "apksigner.jar")
JAVA = os.path.join(JDK_BIN, "java.exe")
JAVAC = os.path.join(JDK_BIN, "javac.exe")
KEYTOOL = os.path.join(JDK_BIN, "keytool.exe")

MIN_SDK = "21"
TARGET_SDK = "34"
KEYSTORE = os.path.join(BUILD, "iloviewer.keystore")
KS_PASS = "iloviewer123"
KS_ALIAS = "iloviewer"
OUT_APK = os.path.join(DIST, "iLOViewer-android.apk")


def run(cmd, **kw):
    print(">>", " ".join(str(c) for c in cmd[:6]), "..." if len(cmd) > 6 else "")
    p = subprocess.run(cmd, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, encoding="utf-8", errors="replace", **kw)
    if p.returncode != 0:
        print(p.stdout)
        raise SystemExit("命令失败，退出码 %d" % p.returncode)
    return p.stdout


def clean():
    for d in [os.path.join(BUILD, "gen"), os.path.join(BUILD, "classes"), os.path.join(BUILD, "dex")]:
        if os.path.isdir(d):
            shutil.rmtree(d)
    for f in ["res.zip", "base.apk", "classes.jar", "unaligned.apk", "aligned.apk"]:
        p = os.path.join(BUILD, f)
        if os.path.exists(p):
            os.remove(p)
    for d in [os.path.join(BUILD, "gen"), os.path.join(BUILD, "classes"), os.path.join(BUILD, "dex"), DIST]:
        os.makedirs(d, exist_ok=True)


def compile_resources():
    res_zip = os.path.join(BUILD, "res.zip")
    run([AAPT2, "compile", "--dir", os.path.join(APP, "res"), "-o", res_zip])
    base_apk = os.path.join(BUILD, "base.apk")
    gen_dir = os.path.join(BUILD, "gen")
    out = run([AAPT2, "link", "-o", base_apk, "-I", ANDROID_JAR,
               "--manifest", os.path.join(APP, "AndroidManifest.xml"),
               "--java", gen_dir,
               "--min-sdk-version", MIN_SDK, "--target-sdk-version", TARGET_SDK,
               "--auto-add-overlay", res_zip])
    if out.strip():
        print(out.strip())
    return base_apk


def compile_java():
    classes_dir = os.path.join(BUILD, "classes")
    sources = []
    for base in [os.path.join(APP, "src"), os.path.join(BUILD, "gen")]:
        for dirpath, _, files in os.walk(base):
            for fn in files:
                if fn.endswith(".java"):
                    sources.append(os.path.join(dirpath, fn))
    classes_jar = os.path.join(BUILD, "classes.jar")
    jar_tool = os.path.join(JDK_BIN, "jar.exe")
    # 先编译，再打成 jar 交给 d8
    run([JAVAC, "-encoding", "UTF-8", "--release", "8", "-nowarn", "-cp", ANDROID_JAR, "-d", classes_dir] + sources)
    run([jar_tool, "cf", classes_jar, "-C", classes_dir, "."])
    return classes_jar


def dex(classes_jar):
    dex_dir = os.path.join(BUILD, "dex")
    run([JAVA, "-Xmx1g", "-cp", D8_JAR, "com.android.tools.r8.D8", "--release",
         "--min-api", MIN_SDK, "--lib", ANDROID_JAR, "--output", dex_dir, classes_jar])
    return os.path.join(dex_dir, "classes.dex")


def package_apk(base_apk, classes_dex):
    unaligned = os.path.join(BUILD, "unaligned.apk")
    with zipfile.ZipFile(base_apk, "r") as zin, zipfile.ZipFile(unaligned, "w") as zout:
        for item in zin.infolist():
            data = zin.read(item.filename)
            zi = zipfile.ZipInfo(item.filename, date_time=item.date_time)
            # 保留 aapt2 的压缩方式：resources.arsc 必须为 STORED（未压缩），
            # 否则 targetSdk>=30 时 Android 11+ 会以 RESOURCES_ARSC_COMPRESSED 拒绝安装
            zi.compress_type = item.compress_type
            zout.writestr(zi, data)
        # classes.dex 不压缩存放（zipalign 会保证 4 字节对齐）
        zi = zipfile.ZipInfo("classes.dex", date_time=(2026, 1, 1, 0, 0, 0))
        zi.compress_type = zipfile.ZIP_STORED
        with open(classes_dex, "rb") as f:
            zout.writestr(zi, f.read())
    aligned = os.path.join(BUILD, "aligned.apk")
    run([ZIPALIGN, "-f", "4", unaligned, aligned])
    return aligned


def sign(aligned):
    if not os.path.exists(KEYSTORE):
        print("生成签名密钥库:", KEYSTORE)
        run([KEYTOOL, "-genkeypair", "-keystore", KEYSTORE, "-alias", KS_ALIAS,
             "-keyalg", "RSA", "-keysize", "2048", "-validity", "10950",
             "-storepass", KS_PASS, "-keypass", KS_PASS,
             "-dname", "CN=iLOViewer, OU=Dev, O=iLOViewer, L=Local, ST=Local, C=CN"])
    run([JAVA, "-jar", APKSIGNER_JAR, "sign", "--ks", KEYSTORE, "--ks-key-alias", KS_ALIAS,
         "--ks-pass", "pass:" + KS_PASS, "--key-pass", "pass:" + KS_PASS,
         "--min-sdk-version", MIN_SDK, "--out", OUT_APK, aligned])
    idsig = OUT_APK + ".idsig"
    if os.path.exists(idsig):
        os.remove(idsig)
    return OUT_APK


def verify(apk):
    print("\n==== 签名校验 ====")
    print(run([JAVA, "-jar", APKSIGNER_JAR, "verify", "--verbose", "--min-sdk-version", MIN_SDK, apk]))
    print("==== APK 信息 ====")
    print(run([AAPT2, "dump", "badging", apk]))


def main():
    for p in [JDK_BIN, BUILD_TOOLS, ANDROID_JAR]:
        if not os.path.exists(p):
            raise SystemExit("缺少工具: " + p)
    clean()
    print("== 1/6 编译资源 ==")
    base_apk = compile_resources()
    print("== 2/6 编译 Java ==")
    classes_jar = compile_java()
    print("== 3/6 转换 DEX ==")
    classes_dex = dex(classes_jar)
    print("== 4/6 打包 ==")
    aligned = package_apk(base_apk, classes_dex)
    print("== 5/6 签名 ==")
    apk = sign(aligned)
    print("== 6/6 校验 ==")
    verify(apk)
    print("\n构建完成:", apk, "大小: %.2f MB" % (os.path.getsize(apk) / 1024.0 / 1024.0))


if __name__ == "__main__":
    main()
