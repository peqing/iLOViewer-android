package com.iloviewer.core;

import java.io.IOException;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/** /json/rc_info 返回的远程控制台连接参数。 */
public final class RcInfo {
    public String encKey;
    public int encType;
    public int rcPort;
    public String vmKey;
    public int vmPort;
    public String cmdEncKey;
    public String protocolVersion;
    public Set<String> optionalFeatures = new HashSet<String>();
    public String serverName;
    public String iloFqdn;
    public int blade;

    public static final String FEATURE_ENCRYPT_KEY = "ENCRYPT_KEY";
    public static final String FEATURE_ENCRYPT_VMKEY = "ENCRYPT_VMKEY";
    public static final String FEATURE_ENCRYPT_CMD = "ENCRYPT_CMD";

    public boolean has(String feature) {
        return optionalFeatures.contains(feature);
    }

    public static RcInfo from(Map<String, Object> body) throws IOException {
        RcInfo r = new RcInfo();
        Object encKey = body.get("enc_key");
        Object vmKey = body.get("vm_key");
        Object cmdEncKey = body.get("cmd_enc_key");
        Object protocolVersion = body.get("protocol_version");
        Object optionalFeatures = body.get("optional_features");
        Object encType = body.get("enc_type");
        Object rcPort = body.get("rc_port");
        Object vmPort = body.get("vm_port");
        Object serverName = body.get("server_name");
        Object iloFqdn = body.get("ilo_fqdn");
        Object blade = body.get("blade");

        if (!(protocolVersion instanceof String) || !(optionalFeatures instanceof String)
                || !(encType instanceof Number) || !(encKey instanceof String)
                || !(vmKey instanceof String) || !(cmdEncKey instanceof String)
                || !(rcPort instanceof Number) || !(vmPort instanceof Number)
                || !(serverName instanceof String) || !(iloFqdn instanceof String)
                || !(blade instanceof Number)) {
            throw new IOException("rc_info 响应格式不符合预期");
        }
        String ek = (String) encKey;
        String vk = (String) vmKey;
        String ck = (String) cmdEncKey;
        if (!ek.matches("[0-9a-fA-F]{32}") || !vk.matches("[0-9a-fA-F]{32}") || !ck.matches("[0-9a-fA-F]{32}")) {
            throw new IOException("rc_info 加密密钥格式不符合预期");
        }
        r.encKey = ek;
        r.vmKey = vk;
        r.cmdEncKey = ck;
        r.encType = ((Number) encType).intValue();
        r.rcPort = ((Number) rcPort).intValue();
        r.vmPort = ((Number) vmPort).intValue();
        r.protocolVersion = (String) protocolVersion;
        r.serverName = (String) serverName;
        r.iloFqdn = (String) iloFqdn;
        r.blade = ((Number) blade).intValue();
        for (String f : ((String) optionalFeatures).split(";")) {
            if (f.length() > 0) r.optionalFeatures.add(f);
        }
        return r;
    }
}
