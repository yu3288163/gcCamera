package com.sy.camera.utils;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Locale;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * 防伪码（防伪验真体系 v2）
 * ============================================================
 * 设计目标：让"改手机时间/地点/PS 水印"无法以假乱真，并提供可核验手段。
 *
 * 原理：
 *   防伪码 = HMAC-SHA256( 网络时间戳 | 经纬度 | 设备指纹 | 随机数nonce ,  共享密钥SECRET )
 *           取前 8 字节 → 16 位大写十六进制短码（如 3F9A1C7E2B8D4A60）
 *
 *   验真二维码 = 编码一个 URL，把 code/时间/经纬度/设备/nonce 全部带上：
 *     {VERIFY_BASE_URL}?c=CODE&t=TIME&g=LAT%2CLNG&d=DEVID&n=NONCE
 *
 *   验真站（PHP，部署在 phpstudy）用【同一把 SECRET】对 (t|g|d|n) 重新算一次 HMAC，
 *   与照片里的 c 比对：一致 → 真；不一致 → 伪造。
 *
 * 安全性说明（务必理解）：
 *   ★ 此方案防的是"不知道 SECRET 的人伪造"——普通用户改时间/地点、PS 水印、复制他人照片，
 *     都生成不出合法防伪码，验真站一律判"伪造"。
 *   ★ 它【不能】防"逆向 App 拿到 SECRET 后批量伪造"。要做到绝对不可伪造，
 *     需启用『服务端在线签名模式』：拍照时把数据 POST 给服务端，由【仅服务端持有】的密钥签名，
 *     返回防伪码（见 verify 站点的 sign.php 与 README）。本文件默认走本地 HMAC（离线可用）。
 *
 * ★★★ 部署必读 ★★★
 *   1) 修改下方 SECRET 为你自己的密钥（App 与 PHP 验真站必须完全一致）。
 *   2) 修改 VERIFY_BASE_URL 指向你部署的验真站地址（手机扫码要能打开，
 *      故需填 phpstudy 所在的局域网/公网地址，不能填 localhost）。
 */
public class AntiFakeCode {

    /** 共享防伪密钥：必须与 PHP 验真站 config.php 的 SECRET 完全一致！部署前务必修改。 */
    public static final String SECRET = "SYCAM_SERVER_2026_SECRET_CHANGE_ME";

    /** 验真站基址：必须与后台部署地址一致（即 ApiClient.BASE_URL + "/verify"）。
     *  make() 会自动拼接 ?c=...&t=...&g=...&d=...&n=... ；此处只写到 /verify 即可。 */
    public static String VERIFY_BASE_URL = "http://1668868.xyz:8086/verify";

    /** 跟随当前 App 选中的后台域名（切换主/备线路后同步更新） */
    public static void setVerifyBaseUrl(String baseUrl) {
        if (baseUrl != null && !baseUrl.trim().isEmpty()) {
            String s = baseUrl.trim();
            while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
            VERIFY_BASE_URL = s + "/verify";
        }
    }

    /** 一次防伪的全部数据（拍照时生成，用于水印 + 二维码 + 验真弹窗） */
    public static class Ticket {
        public long timeMs;     // 网络时间戳（毫秒）
        public String geo;      // 经纬度 "lat,lng"
        public String dev;      // 设备指纹（ANDROID_ID）
        public String nonce;    // 随机串（防重放 / 让每张照片码唯一）
        public String code;     // 防伪码（16 位大写十六进制）
        public String url;      // 验真二维码内容（完整 URL）
    }

    /** 生成一次完整的防伪票据（含二维码 URL） */
    public static Ticket make(long timeMs, double lat, double lng, String deviceId) {
        Ticket t = new Ticket();
        t.timeMs = timeMs;
        t.geo = String.format(Locale.US, "%.6f,%.6f", lat, lng);
        t.dev = (deviceId == null) ? "" : deviceId;
        t.nonce = randomHex(8);
        String payload = t.timeMs + "|" + t.geo + "|" + t.dev + "|" + t.nonce;
        t.code = hmacHex(payload, 16);   // 前 16 个 hex 字符（=8 字节）
        // 验真 URL：把关键信息 + 完整 payload 签名带上，扫码即验
        String base = VERIFY_BASE_URL
                + "?c=" + t.code
                + "&t=" + t.timeMs
                + "&g=" + t.geo.replace(",", "%2C")
                + "&d=" + t.dev
                + "&n=" + t.nonce;
        // URL 里的签名 s 用于『服务端在线签名模式』快速校验（本地 HMAC 模式下验真站用 c 校验即可）
        t.url = base + "&s=" + hmacHex(payload, 64);
        return t;
    }

    /** 仅供预览显示的轻量防伪码（不含 nonce，避免每秒重算二维码）。返回 16 位十六进制。 */
    public static String previewCode(long timeMs, double lat, double lng, String deviceId) {
        String geo = String.format(Locale.US, "%.6f,%.6f", lat, lng);
        String dev = (deviceId == null) ? "" : deviceId;
        return hmacHex(timeMs + "|" + geo + "|" + dev, 16);
    }

    // ==================== 算法 ====================

    /** HMAC-SHA256，返回十六进制串；len 为期望的十六进制字符数（会截取到前 len 个） */
    private static String hmacHex(String data, int len) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(SECRET.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] raw = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte b : raw) sb.append(String.format("%02X", b));
            String hex = sb.toString();
            return len >= hex.length() ? hex : hex.substring(0, len);
        } catch (Exception e) {
            // 极端兜底：用普通 SHA-256 退化，保证总有值（此时验真站无法核验，但不会出现空码）
            try {
                MessageDigest md = MessageDigest.getInstance("SHA-256");
                byte[] h = md.digest(data.getBytes(StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                for (byte b : h) sb.append(String.format("%02X", b));
                String hex = sb.toString();
                return len >= hex.length() ? hex : hex.substring(0, len);
            } catch (Exception ex) {
                return String.format("%016X", System.nanoTime());
            }
        }
    }

    private static String randomHex(int bytes) {
        SecureRandom r = new SecureRandom();
        byte[] buf = new byte[bytes];
        r.nextBytes(buf);
        StringBuilder sb = new StringBuilder();
        for (byte b : buf) sb.append(String.format("%02X", b));
        return sb.toString();
    }
}
