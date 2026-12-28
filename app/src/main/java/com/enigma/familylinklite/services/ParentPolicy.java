package com.enigma.familylinklite.services;

import java.util.*;

final class ParentPolicy {
    private ParentPolicy(){}
    private static final Set<String> ALLOWED =
        Collections.unmodifiableSet(new HashSet<>(Arrays.asList("activate_parent", "hello", "usage",
            "current_app", "ping", "message", "chat", "quick_chat", "chat_status", "volume",
            "child_audio_status", "lock_screen", "lock_timeout", "disable_use", "enable_use", "stop_timeout",
            "snooze_ask_parent", "list_apps", "blocked_apps", "block_app", "unblock_app", "app_icon",
            "block_current", "timeout_app", "timeout_current_app", "profile", "call_child")));

    static boolean accepts(String expected,String sender,String type,boolean guest,boolean pending,
                           long sent,long now,long deadline){
        if(expected.isEmpty()||!expected.equals(sender)||sent<now-120000||sent>now+120000)return false;
        if(pending)return guest&&now<deadline&&"activate_parent".equals(type);
        if(guest)return ALLOWED.contains(type);
        return !"activate_parent".equals(type);
    }
}
