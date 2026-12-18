package io.rebrowser;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Set;
import static io.rebrowser.Access.*;

/** Actor IDs are fingerprints produced by Access.verify, never fields supplied in a command. */
public final class Authority {
    private final String root;
    private final boolean designated;

    public Authority(String root, String binding, Set<String> devices) {
        this.root = root;
        designated = !binding.isEmpty() && devices.contains(binding);
    }

    public static String binding(String packageName, String androidId) throws GeneralSecurityException {
        if (androidId == null || !androidId.matches("[0-9a-f]{1,16}") || androidId.matches("0+") || androidId.equals("9774d56d682e549c")) return "";
        return Access.id(("ReBrowser/device/v1\n" + packageName + "\n" + androidId).getBytes(StandardCharsets.UTF_8));
    }

    public boolean isRoot(String actor) { return root.equals(actor); }
    public boolean designated() { return designated; }

    public Grant resolve(String actor, boolean disabled, String stored, long until, long now) {
        if (isRoot(actor) && designated && !disabled) return new Grant(Role.DEVICE, "all", 0);
        if (until > now) return new Grant(Role.TEMP, "all", until);
        if (stored == null) return null;
        String[] fields = stored.split(":", 2);
        Role role = Role.valueOf(fields[0]);
        // Neither an old device grant nor a previously promoted arbitrary key confers root.
        if (role == Role.DEVICE || role == Role.TEMP || (role == Role.ROOT && !isRoot(actor))) return null;
        return new Grant(role, fields[1], 0);
    }

    public void checkApproval(String id, Role role, boolean temporaryRequest, boolean authenticatedOwner) {
        if (role == Role.DEVICE) throw new SecurityException("专属权限仅由设备绑定和根签名决定");
        if (temporaryRequest != (role == Role.TEMP)) throw new SecurityException("临时会话不能转为长期授权");
        if (!temporaryRequest && isRoot(id) != (role == Role.ROOT)) throw new SecurityException("长期根授权仅限预置根公钥");
        if ((role == Role.ROOT || role == Role.TEMP) && !authenticatedOwner) throw new SecurityException("需机主在本机认证");
    }
}
