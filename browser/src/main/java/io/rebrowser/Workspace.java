package io.rebrowser;

import android.content.SharedPreferences;
import android.util.Log;
import java.util.*;
import org.json.*;

final class Workspace {
    static final class Tab {
        String url;
        boolean desktop;
        Tab(String url){this.url=url;}
    }
    static final class Space {
        final String id;
        String name;
        final ArrayList<Tab> tabs=new ArrayList<>();
        int index;
        boolean temporary, parked;
        Space(String id,String name){this.id=id;this.name=name;}
        Tab tab(){return tabs.get(index);}
        void add(String url){index=tabs.size();tabs.add(new Tab(url));}
        void remove(int i){tabs.remove(i);if(i<=index&&index>0)index--;if(tabs.isEmpty())add("");}
    }
    final ArrayList<Space> spaces=new ArrayList<>();
    final ArrayList<String> history=new ArrayList<>(), stars=new ArrayList<>();
    private final SharedPreferences storage;
    Space current;
    Workspace(SharedPreferences storage){
        this.storage=storage;
        try {
            JSONObject data=new JSONObject(storage.getString("state","{}"));
            loadList(data.optJSONArray("history"),history);loadList(data.optJSONArray("stars"),stars);
            JSONArray list=data.optJSONArray("spaces");
            for(int i=0;list!=null&&i<list.length();i++){
                JSONObject item=list.getJSONObject(i);
                String id=item.getString("id");
                Space s=new Space(id,item.getString("name"));s.parked=item.optBoolean("parked");
                JSONArray pages=item.getJSONArray("tabs");
                for(int j=0;j<pages.length();j++){
                    JSONObject page=pages.getJSONObject(j);s.add(page.getString("url"));s.tab().desktop=page.optBoolean("desktop");
                }
                s.index=item.getInt("index");spaces.add(s);
                if(!s.parked&&(current==null||id.equals(data.optString("current"))))current=s;
            }
        }catch(JSONException invalid){Log.w("Workspace","无法还原工作区",invalid);}
        if(spaces.isEmpty()){
            current=new Space("primary","日常");current.add("");spaces.add(current);
        }else if(current==null){current=spaces.get(0);current.parked=false;}
    }
    private static void loadList(JSONArray list,List<String> target)throws JSONException{
        for(int i=0;list!=null&&i<list.length();i++)target.add(list.getString(i));
    }
    void create(String name,boolean temporary){
        current=new Space(UUID.randomUUID().toString(),name);current.temporary=temporary;
        current.add("");spaces.add(current);save();
    }
    void visit(String url){
        current.tab().url=url;
        if(!current.temporary&&storage.getBoolean("history",true)){
            history.remove(url);history.add(0,url);if(history.size()>300)history.remove(history.size()-1);
        }
    }
    void discard(android.content.Context context,Space space){
        spaces.remove(space);
        if(space==current){current=spaces.get(0);current.parked=false;}
        if(!space.temporary)Backend.factory.forget(context,space.id);
    }
    void save(){
        try {
            JSONObject data=new JSONObject().put("history",new JSONArray(history)).put("stars",new JSONArray(stars));
            if(!current.temporary)data.put("current",current.id);
            JSONArray list=new JSONArray();
            for(Space s:spaces){
                if(s.temporary)continue;
                JSONObject item=new JSONObject().put("id",s.id);list.put(item);
                JSONArray pages=new JSONArray();
                for(Tab t:s.tabs)pages.put(new JSONObject().put("url",t.url).put("desktop",t.desktop));
                item.put("name",s.name).put("tabs",pages).put("index",s.index).put("parked",s.parked);
            }
            storage.edit().putString("state",data.put("spaces",list).toString()).apply();
        }catch(JSONException e){throw new IllegalStateException(e);}
    }
}
