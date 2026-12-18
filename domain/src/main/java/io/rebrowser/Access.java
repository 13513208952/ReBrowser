package io.rebrowser;

import java.security.*;
import java.security.interfaces.ECPublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Authorization is evaluated again on each command, never cached by the desktop. */
public final class Access {
    public enum Role { VIEW, OPERATOR, DEVELOPER, TEMP, ROOT, DEVICE }
    public static final long TEMP_MS=900_000L;
    public static final class Grant {
        public final Role role;
        public final String scope;
        public final long until;
        public Grant(Role role,String scope,long until){this.role=role;this.scope=scope;this.until=until;}
        public boolean permits(String action,String target,long now){
            if(role==Role.TEMP&&now>=until)return false;
            if(!scope.equals("all")&&!scope.equals(target))return false;
            return switch(action){
                case "status","workspaces" -> true;
                case "pause","resume","activate","player" -> role!=Role.VIEW;
                case "diagnostics","release","limit","javascript","downloads" -> role!=Role.VIEW&&role!=Role.OPERATOR;
                case "audit","admins","grant","revoke" -> role==Role.ROOT||role==Role.DEVICE||role==Role.TEMP;
                default -> false;
            };
        }
    }
    public static String id(byte[] der)throws GeneralSecurityException{
        return Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(der));
    }
    private final String instance;
    private final Map<String,Long> challenges=new LinkedHashMap<>();
    public Access(String instance){this.instance=instance;}
    public synchronized String issue(long now){
        challenges.values().removeIf(expiry->expiry<=now);
        if(challenges.size()>=32)challenges.remove(challenges.keySet().iterator().next());
        String nonce=instance+"."+UUID.randomUUID();challenges.put(nonce,now+60_000);return nonce;
    }
    public synchronized String verify(String nonce,String payload,byte[] der,byte[] signature,long now)throws GeneralSecurityException{
        Long expiry=challenges.remove(nonce);
        if(expiry==null||expiry<=now||payload.length()>4096)throw new SignatureException("挑战已失效");
        ECPublicKey key=(ECPublicKey)KeyFactory.getInstance("EC").generatePublic(new X509EncodedKeySpec(der));
        if(key.getParams().getCurve().getField().getFieldSize()!=256||!Arrays.equals(der,key.getEncoded()))throw new InvalidKeyException();
        Signature verifier=Signature.getInstance("SHA256withECDSA");verifier.initVerify(key);
        verifier.update(("ReBrowser/2\n"+nonce+"\n"+payload).getBytes(StandardCharsets.UTF_8));
        if(!verifier.verify(signature))throw new SignatureException("签名不匹配");
        return id(der);
    }
}
