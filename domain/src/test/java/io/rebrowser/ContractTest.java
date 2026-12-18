package io.rebrowser;

import org.junit.Test;
import java.security.*;
import java.nio.charset.StandardCharsets;
import static org.junit.Assert.*;
import static io.rebrowser.Access.Role.*;

public class ContractTest {
    @Test public void diagnosticScopeAndRetention(){
        for(var role:new Access.Role[]{VIEW,OPERATOR})
            assertFalse(new Access.Grant(role,"all",0).permits("diagnostics","music",1));
        var dev=new Access.Grant(DEVELOPER,"music",0);
        assertTrue(dev.permits("diagnostics","music",1));
        assertFalse(dev.permits("diagnostics","all",1));
        assertFalse(dev.permits("diagnostics","mail",1));
        assertFalse(new Access.Grant(TEMP,"all",5).permits("diagnostics","music",5));
        Diagnostics d=new Diagnostics();
        d.add("music",Diagnostics.Event.LIBRARY_READY);
        for(int i=0;i<127;i++)d.add("mail",Diagnostics.Event.LOAD);
        d.script("music","SOURCE_UNAVAILABLE");
        d.script("music","private text");
        d.script("music","LAUNCHED");
        d.script("mail","SOURCE_READY");
        assertEquals(128,d.snapshot("all").size());
        assertEquals(1,d.snapshot("music").size());
        assertEquals(Diagnostics.Event.SOURCE_UNAVAILABLE,d.snapshot("all").get(0).event);
        assertEquals("mail",d.snapshot("mail").get(0).module);
    }
    @Test public void photoDependsOnDeviceExceptExplicitChoice(){
        assertEquals("classic",BrowserRules.wallpaper(true,true,""));
        assertEquals("orb",BrowserRules.wallpaper(true,false,""));
        for(boolean horizontal:new boolean[]{true,false}){
            assertEquals("orb",BrowserRules.wallpaper(false,horizontal,""));
            assertEquals("ice",BrowserRules.wallpaper(true,horizontal,"ice"));
        }
    }
    @Test public void lockRequiresCurrentSecureHost(){
        assertFalse(BrowserRules.verified("https://example.org/",""));
        assertFalse(BrowserRules.verified("http://example.org/","example.org"));
        assertFalse(BrowserRules.verified("https://www.example.org/","example.org"));
        assertFalse(BrowserRules.verified("https://example.org.invalid/","example.org"));
        assertTrue(BrowserRules.verified("https://EXAMPLE.org/path","example.org"));
    }
    @Test public void onlyOfficialHttpsSites(){
        assertTrue(Sites.trusted("music","https://music.163.com/st/webplayer"));
        assertFalse(Sites.trusted("music","https://music.163.com.evil.invalid/st/webplayer"));
        assertFalse(Sites.trusted("music","https://x@music.163.com/"));
        assertFalse(Sites.trusted("music","http://music.163.com/"));
        assertFalse(Sites.trusted("music","https://music.163.com:8080/"));
        assertFalse(Sites.trusted("mail","https://chatgpt.com/"));
        assertFalse(BrowserRules.web("javascript:alert(1)"));
        assertEquals("https://www.bing.com/search?q=hello+world",BrowserRules.address("hello world","bing"));
        assertEquals("https://example.org/",BrowserRules.address("example.org/","bing"));
    }
    @Test public void leastPrivilegeAndExpiry(){
        Access.Grant ops=new Access.Grant(OPERATOR,"mail",0);
        assertTrue(ops.permits("pause","mail",0));assertFalse(ops.permits("pause","music",0));assertFalse(ops.permits("grant","mail",0));
        assertFalse(new Access.Grant(VIEW,"all",0).permits("pause","mail",0));
        assertFalse(new Access.Grant(VIEW,"all",0).permits("activate","browser",0));
        assertFalse(new Access.Grant(VIEW,"music",0).permits("player","music",0));
        assertFalse(ops.permits("player","music",0));
        assertTrue(new Access.Grant(OPERATOR,"music",0).permits("player","music",0));
        assertFalse(new Access.Grant(TEMP,"music",10).permits("player","music",10));
        assertFalse(ops.permits("workspaces","browser",0));
        assertTrue(new Access.Grant(OPERATOR,"browser",0).permits("activate","browser",0));
        assertFalse(new Access.Grant(DEVELOPER,"all",0).permits("revoke","mail",0));
        Access.Grant temp=new Access.Grant(TEMP,"all",Access.TEMP_MS);
        assertTrue(temp.permits("grant","chat",899999));assertFalse(temp.permits("status","all",900000));
        for(Access.Role role:new Access.Role[]{ROOT,DEVICE}){
            Access.Grant g=new Access.Grant(role,"all",0);assertTrue(g.permits("revoke","all",Long.MAX_VALUE));assertFalse(g.permits("unknown","all",0));
        }
    }
    @Test public void devicePrivilegeRequiresBothRootSignatureAndLocalBinding()throws Exception{
        var generator=KeyPairGenerator.getInstance("EC");generator.initialize(256);
        var root=generator.generateKeyPair();var other=generator.generateKeyPair();
        String id=Access.id(root.getPublic().getEncoded());
        String binding=Authority.binding("test","abcd1234");
        var devices=java.util.Set.of(binding);
        Authority designated=new Authority(id,binding,devices);
        Access protocol=new Access("installed");
        String nonce=protocol.issue(0);
        assertThrows(SignatureException.class,()->protocol.verify(nonce,"status",root.getPublic().getEncoded(),sign(other,nonce),1));
        for(KeyPair pair:new KeyPair[]{root,other}){
            String request=protocol.issue(0);
            String actor=protocol.verify(request,"status",pair.getPublic().getEncoded(),sign(pair,request),1);
            var grant=designated.resolve(actor,false,null,0,1);
            if(pair==root)assertEquals(DEVICE,grant.role);else assertNull(grant);
        }
        for(String wrong:new String[]{Authority.binding("test","abcd1235"),Authority.binding("other","abcd1234"),
                Authority.binding("test",null),Authority.binding("test","0000")}){
            assertNull(new Authority(id,wrong,devices).resolve(id,false,"DEVICE:all",0,0));
        }
        assertNull(new Authority(id,binding,java.util.Set.of()).resolve(id,false,null,0,0));
        assertNull(designated.resolve(id,true,null,0,0));
        assertThrows(SecurityException.class,()->designated.checkApproval(id,DEVICE,false,true));
    }
    @Test public void ordinaryRootRequiresPinnedKeyAndOwner(){
        var normal=new Authority("root","phone",java.util.Set.of());
        assertNull(normal.resolve("root",false,null,0,0));
        assertThrows(SecurityException.class,()->normal.checkApproval("root",ROOT,false,false));
        assertThrows(SecurityException.class,()->normal.checkApproval("random",ROOT,false,true));
        assertNull(normal.resolve("random",false,"ROOT:all",0,0));
        normal.checkApproval("root",ROOT,false,true);
        assertEquals(ROOT,normal.resolve("root",false,"ROOT:all",0,Long.MAX_VALUE).role);
        assertNull(normal.resolve("root",false,null,0,Long.MAX_VALUE));
    }
    @Test public void temporaryOwnerNeedsNoRootAndExpiresExactly(){
        var normal=new Authority("root","phone",java.util.Set.of());
        assertThrows(SecurityException.class,()->normal.checkApproval("session",TEMP,true,false));
        assertThrows(SecurityException.class,()->normal.checkApproval("session",DEVELOPER,true,true));
        normal.checkApproval("session",TEMP,true,true);
        for(String actor:new String[]{"@owner","session"}){
            assertTrue(normal.resolve(actor,false,null,Access.TEMP_MS,899999).permits("admins","all",899999));
            assertNull(normal.resolve(actor,false,null,Access.TEMP_MS,900000));
            assertNull(normal.resolve(actor,false,null,0,1));
        }
        assertNull(normal.resolve("other",false,null,0,1));
    }
    @Test public void singleUseChallengeBoundToInstallationAndOperation()throws Exception{
        KeyPairGenerator gen=KeyPairGenerator.getInstance("EC");gen.initialize(256);KeyPair pair=gen.generateKeyPair();byte[] pub=pair.getPublic().getEncoded();
        Access a=new Access("one"),b=new Access("two");
        String nonce=a.issue(10);byte[] signature=sign(pair,nonce);
        assertThrows(SignatureException.class,()->b.verify(nonce,"status",pub,signature,11));
        assertEquals(Access.id(pub),a.verify(nonce,"status",pub,signature,11));
        assertThrows(SignatureException.class,()->a.verify(nonce,"status",pub,signature,12));
        String changed=a.issue(20);assertThrows(SignatureException.class,()->a.verify(changed,"pause",pub,sign(pair,changed),21));
        String stale=a.issue(20);assertThrows(SignatureException.class,()->a.verify(stale,"status",pub,sign(pair,stale),60020));
    }
    private byte[] sign(KeyPair pair,String nonce)throws Exception{
        Signature signer=Signature.getInstance("SHA256withECDSA");signer.initSign(pair.getPrivate());
        signer.update(("ReBrowser/2\n"+nonce+"\nstatus").getBytes(StandardCharsets.UTF_8));return signer.sign();
    }
}
