package io.rebrowser;

import java.net.URI;
import java.util.*;

public final class Sites {
    private Sites(){}
    public static Set<String> origins(String name){
        return switch(name){
            case "music" -> new HashSet<>(Arrays.asList("https://music.163.com","https://y.music.163.com"));
            case "chat" -> Collections.singleton("https://chatgpt.com");
            case "mail" -> new HashSet<>(Arrays.asList("https://outlook.live.com","https://outlook.office.com"));
            case "rain" -> new HashSet<>(Arrays.asList("https://*.yuketang.cn","https://yuketang.cn"));
            default -> Collections.emptySet();
        };
    }
    public static boolean trusted(String name,String url){
        if(!BrowserRules.web(url))return false;
        URI u=URI.create(url);
        if(!"https".equals(u.getScheme())||u.getPort()!=-1&&u.getPort()!=443)return false;
        if(name.equals("rain"))return BrowserRules.within(url,"yuketang.cn");
        return origins(name).contains("https://"+u.getHost());
    }
}
