package com.joelau.notifyisland;
import android.app.*;
import android.content.*;
import android.os.*;
import java.util.*;

final class IslandHost {
    final ModuleMain module; final SharedPreferences prefs;
    final CallWatcher calls=new CallWatcher(this);
    final Handler main=new Handler(Looper.getMainLooper());
    final EntryStore<Intent> store=new EntryStore<>();
    private final ClassLoader loader;
    private Context context; private NativeIsland nativeIsland;
    /** SystemUI's remote settings are read-only; pickup state lives in a writable local file. */
    private SharedPreferences pickupPrefs;
    private String visibleKey; private boolean failed; private long alarmVersion;
    private boolean launchingSmall;
    private String pickupKey; private EntryStore.Entry<Intent> pickupEntry;
    private long pickupExpireAt; private long pickupSeq; private PendingIntent pickupClick;
    private final SharedPreferences.OnSharedPreferenceChangeListener settings=(p,k)->main.post(this::settingsChanged);
    IslandHost(ModuleMain m,SharedPreferences p,ClassLoader cl){module=m;prefs=p;loader=cl;}
    boolean available(){return nativeIsland!=null&&!failed;}
    void attach(Service service){
        if(context!=null)return;context=service.getApplicationContext();
        pickupPrefs=context.getSharedPreferences("pickup_state",Context.MODE_PRIVATE);
        try{nativeIsland=new NativeIsland(this,loader,context);nativeIsland.install();}
        catch(Throwable t){failed=true;module.error("Native island capability mismatch",t);}
        Wire.register(context,new BroadcastReceiver(){public void onReceive(Context c,Intent i){
            Wire.pong(c,i,prefs,"island",failed?"当前系统接口不匹配，已安全停用":"原子岛显示服务已连接 · "+OriginProfile.current());
        }},Wire.PING,null);
        if(failed)return;
        Wire.register(context,new BroadcastReceiver(){public void onReceive(Context c,Intent i){
            String pkg=i.getStringExtra("package");
            if(pkg==null)return;
            calls.peer(pkg,i.getStringExtra("name"),i.getByteArrayExtra("avatar"));
        }},Wire.PEER_REPLY,null);
        Wire.register(context,new BroadcastReceiver(){public void onReceive(Context c,Intent i){
            String op=i.getStringExtra("op");
            if(!"reload".equals(op)&&!"apply".equals(op))return;
            try{
                String left=i.getStringExtra("left"),right=i.getStringExtra("right");
                if(i.hasExtra("custom_bg"))prefs.edit().putBoolean("custom_bg",i.getBooleanExtra("custom_bg",false)).apply();
                if(left!=null||right!=null){
                    android.content.SharedPreferences.Editor editor=prefs.edit();
                    if(left!=null)editor.putString(MessageDisplay.LEFT_PREF,left);
                    if(right!=null)editor.putString(MessageDisplay.RIGHT_PREF,right);
                    editor.apply();
                }
                module.info("Settings "+op+" requested");
                if(nativeIsland!=null)nativeIsland.refreshAppearance();
                EntryStore.Entry<Intent> current=store.active();
                if(current==null){hide();return;}
                if("apply".equals(op)){
                    // 岛正显示时才重建；否则新样式随下一封通知自然生效，不主动弹岛。
                    if(visibleKey==null)return;
                    hide();
                }
                show(current);
            }
            catch(Throwable t){module.error("Reload island",t);}
        }},Wire.RELOAD,null);
        Wire.register(context,new BroadcastReceiver(){public void onReceive(Context c,Intent i){
            if(!prefs.getString("bridge_token","").equals(i.getStringExtra("token")))return;
            pickup(i);
        }},Wire.PICKUP,null);
        Wire.register(context,new BroadcastReceiver(){public void onReceive(Context c,Intent i){
            String pickupOp=i.getStringExtra("op");
            if("pickup".equals(pickupOp)||"pickup_remove".equals(pickupOp)){pickup(i);return;}
            if("diagnose_icon".equals(i.getStringExtra("op"))){nativeIsland.dumpIconDiagnostics();return;}
            if("dump_tree".equals(i.getStringExtra("op"))){nativeIsland.dumpTree();return;}
            if("dump_prefs".equals(i.getStringExtra("op"))){
                StringBuilder sb=new StringBuilder("Prefs: ");
                for(java.util.Map.Entry<String,?> e:prefs.getAll().entrySet())sb.append(e.getKey()).append("=").append(e.getValue()).append("; ");
                module.info(sb.toString());return;
            }
            if("probe".equals(i.getStringExtra("op"))){
                c.sendBroadcast(new Intent(Wire.ACK).setPackage(Wire.SYSUI).putExtra("ready",available()));return;
            }
            try{receive(i);}catch(Throwable t){fail(t);}
            if(i.hasExtra("delivery"))c.sendBroadcast(new Intent(Wire.ACK).setPackage(Wire.SYSUI).addFlags(Intent.FLAG_RECEIVER_FOREGROUND).putExtra("ready",available()).putExtra("key",i.getStringExtra("key")).putExtra("delivery",i.getLongExtra("delivery",-1)));
        }},Wire.EVENT,Wire.PRIVILEGED_SENDER);
        prefs.registerOnSharedPreferenceChangeListener(settings);
        module.info("Native island adapter ready");
        calls.start();
        restorePickup();
    }
    /** A pickup code came from any app or SMS notification, outside the message scope. */
    private void pickup(Intent i){
        String code=i.getStringExtra("pickup_code");
        if(code==null||code.isBlank())return;
        code=code.trim().toUpperCase(java.util.Locale.ROOT);
        if("pickup_remove".equals(i.getStringExtra("op"))){
            if(code.equals(pickupPrefs.getString("code","")))clearPickup();
            return;
        }
        if(!prefs.getBoolean("enabled",true)||!prefs.getBoolean("pickup_code",true))return;
        long post=i.getLongExtra("pickup_time",0L);
        if(post>0&&System.currentTimeMillis()-post>PickupCodes.TTL_MS)return;
        String station=i.getStringExtra("pickup_station");
        String label=i.getStringExtra("label");
        String courier=i.getStringExtra("pickup_courier");
        String pkg=i.getStringExtra("package");
        if(pkg==null||pkg.isBlank())return;
        PendingIntent click=i.getParcelableExtra("click");
        String key=PickupCodes.keyFor(code,station);
        if(pickupKey!=null&&!pickupKey.equals(key)){try{nativeIsland.remove(pickupKey);}catch(Throwable t){module.error("Remove old pickup",t);}}
        Intent payload=new Intent();
        payload.putExtra("title",station==null||station.isBlank()
                ?(PickupCodes.WAITING.equals(code)?"待取件":"取件码"):station);
        payload.putExtra("body",code);
        payload.putExtra("pickup_code",code);
        payload.putExtra("pickup_station",station);
        payload.putExtra("pickup_courier",courier);
        payload.putExtra("label",label);
        payload.putExtra("click",click);
        pickupEntry=new EntryStore.Entry<>(key,pkg,"pickup:"+code,code,0,payload,++pickupSeq,SystemClock.elapsedRealtime(),false);
        pickupKey=key;pickupClick=click;
        pickupExpireAt=System.currentTimeMillis()+PickupCodes.TTL_MS;
        pickupPrefs.edit().putString("code",code).putString("station",station==null?"":station)
                .putString("label",label==null?"":label).putString("pkg",pkg)
                .putString("courier",courier==null?"":courier).putLong("expire_at",pickupExpireAt).apply();
        try{nativeIsland.show(pickupEntry,0);}catch(Throwable t){module.error("Show pickup island",t);}
        module.info("Pickup island code="+code+" station="+station+" pkg="+pkg);
        schedulePickup();
    }
    private void schedulePickup(){
        long code=pickupSeq;
        long delay=Math.max(1000L,pickupExpireAt-System.currentTimeMillis());
        main.postDelayed(()->{if(code==pickupSeq&&pickupExpireAt>0&&System.currentTimeMillis()>=pickupExpireAt)clearPickup();},delay);
    }
    boolean hasPickup(){return pickupEntry!=null&&pickupKey!=null;}
    void clearPickup(){
        if(pickupKey!=null){try{nativeIsland.remove(pickupKey);}catch(Throwable t){module.error("Remove pickup",t);}}
        pickupKey=null;pickupEntry=null;pickupExpireAt=0;pickupClick=null;pickupSeq++;
        pickupPrefs.edit().remove("code").remove("station").remove("label")
                .remove("pkg").remove("courier").remove("expire_at").apply();
        module.info("Pickup island cleared");
    }
    EntryStore.Entry<Intent> entryForId(String id){
        if(id==null)return null;
        String key=id.startsWith(Wire.PREFIX)?id.substring(Wire.PREFIX.length()):id;
        if(pickupEntry!=null&&key.equals(pickupKey))return pickupEntry;
        return store.get(key);
    }
    private void restorePickup(){
        try{
            String code=pickupPrefs.getString("code","");
            if(code.isEmpty())return;
            long expire=pickupPrefs.getLong("expire_at",0L);
            if(expire<=System.currentTimeMillis()){clearPickup();return;}
            String station=pickupPrefs.getString("station","");
            String label=pickupPrefs.getString("label","");
            String pkg=pickupPrefs.getString("pkg","");
            String courier=pickupPrefs.getString("courier","");
            if(pkg.isEmpty())return;
            Intent payload=new Intent().putExtra("title",station.isEmpty()?"取件码":station)
                    .putExtra("body",code).putExtra("pickup_code",code).putExtra("pickup_station",station)
                    .putExtra("pickup_courier",courier).putExtra("label",label);
            PendingIntent click=null;
            try{
                Intent launch=context.getPackageManager().getLaunchIntentForPackage(pkg);
                if(launch!=null){launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);click=PendingIntent.getActivity(context,0,launch,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);}
            }catch(Throwable ignored){}
            payload.putExtra("click",click);
            String key=PickupCodes.keyFor(code,station);
            pickupEntry=new EntryStore.Entry<>(key,pkg,"pickup:"+code,code,0,payload,++pickupSeq,SystemClock.elapsedRealtime(),false);
            pickupKey=key;pickupExpireAt=expire;pickupClick=click;
            nativeIsland.show(pickupEntry,0);
            schedulePickup();
            module.info("Pickup island restored code="+code);
        }catch(Throwable t){module.error("Restore pickup island",t);}
    }
    private void receive(Intent i)throws Exception{
        if(failed)return;
        String key=i.getStringExtra("key");if(key==null||key.length()>1024)return;
        if("remove".equals(i.getStringExtra("op"))){
            EntryStore.Entry<Intent> gone=store.get(key);
            if(store.remove(key))hide();
            // The call notification went away: a ringing call that never reached the audio path
            // has to disappear with it instead of lingering on the island.
            if(gone!=null&&gone.call)calls.onCallNoticeRemoved(gone.pkg);
            return;
        }
        String pkg=i.getStringExtra("package");
        if(!prefs.getBoolean("enabled",true))return;
        boolean call=i.getIntExtra("call",0)!=0;
        // A call notification may come from a package outside the message scope: it only feeds the
        // call island, which has its own switch.
        if(!call&&!prefs.getStringSet("scope_packages",Wire.DEFAULTS).contains(pkg))return;
        EntryStore.Entry<Intent> old=store.get(key);
        EntryStore.Entry<Intent> e=store.post(key,pkg,i.getStringExtra("conversation"),i.getStringExtra("fingerprint"),
                i.getIntExtra("number",1),i,SystemClock.elapsedRealtime(),call);
        if(e==null&&old!=null&&!Arrays.equals(old.payload.getByteArrayExtra(SenderAvatar.EXTRA),i.getByteArrayExtra(SenderAvatar.EXTRA))){
            EntryStore.Entry<Intent> refreshed=store.refresh(key,i);
            if(!call&&store.active()==refreshed)e=refreshed;
        }
        // A VoIP call notification is captured only so the call island can read its peer name,
        // portrait and phase; it must not appear as a second message pill or a badge.
        if(call){
            calls.onCallNotice(pkg,i.getStringExtra("title"),i.getStringExtra("body"),
                    i.getStringExtra("alt"),i.getByteArrayExtra(SenderAvatar.EXTRA));
            return;
        }
        if(e==null)return;
        show(e);
    }
    private void show(EntryStore.Entry<Intent> e)throws Exception{
        if(visibleKey!=null&&!visibleKey.equals(e.key))nativeIsland.remove(visibleKey);
        nativeIsland.show(e,store.unread(e.pkg));visibleKey=e.key;schedule(e);
    }
    /** Pickup stays pinned; an ordinary message yields to it and keeps its normal timeout. */
    private boolean keepPermanent(EntryStore.Entry<Intent> e){
        if(!prefs.getBoolean("permanent",false))return false;
        return !hasPickup()||PickupCodes.isPickupKey(e.key);
    }
    private void schedule(EntryStore.Entry<Intent> e){
        long alarm=++alarmVersion;
        // While a pickup is pinned, ordinary messages keep their normal timeout even if the
        // global "messages stay" switch is on: the pickup must return to the main slot.
        if(keepPermanent(e))return;
        long delay=Math.max(0,e.receivedAt+Math.max(3,Math.min(30,prefs.getInt("show_seconds",8)))*1000L-SystemClock.elapsedRealtime());
        main.postDelayed(()->{
            if(alarm==alarmVersion&&!keepPermanent(e)&&store.expire(e.key,e.generation))hide();
        },delay);
    }
    void hold(EntryStore.Entry<Intent> e){
        long alarm=++alarmVersion;
        if(keepPermanent(e))return;
        main.postDelayed(()->{if(alarm==alarmVersion&&!keepPermanent(e)&&store.expire(e.key,e.generation))hide();},120000L);
    }
    /**
     * Re-arm the ordinary auto-hide with a fresh full window. Used when the expanded card folds
     * back into the small pill: the long hold that kept the card open must not outlive it, which
     * used to leave the small island sitting on screen for two minutes.
     */
    void rearm(EntryStore.Entry<Intent> e){
        if(e!=null&&PickupCodes.isPickupKey(e.key))return;
        long alarm=++alarmVersion;
        if(keepPermanent(e))return;
        long delay=Math.max(3,Math.min(30,prefs.getInt("show_seconds",8)))*1000L;
        main.postDelayed(()->{
            if(alarm==alarmVersion&&!keepPermanent(e)&&store.expire(e.key,e.generation))hide();
        },delay);
    }
    private void settingsChanged(){
        if(failed)return;
        if(nativeIsland!=null)nativeIsland.refreshAppearance();
        if(!prefs.getBoolean("enabled",true)){store.clear();hide();clearPickup();return;}
        if(!prefs.getBoolean("pickup_code",true))clearPickup();
        store.filter(prefs.getStringSet("scope_packages",Wire.DEFAULTS));
        EntryStore.Entry<Intent> e=store.active();
        if(e==null)hide();else try{show(e);}catch(Throwable t){fail(t);}
    }
    void hide(){
        ++alarmVersion;
        if(nativeIsland!=null){
            try{nativeIsland.resetCardMotion();}catch(Throwable t){module.error("Reset card motion",t);}
            try{nativeIsland.clearCapsuleBackgrounds();}catch(Throwable t){module.error("Clear capsule",t);}
        }
        boolean removedMessage=visibleKey!=null;
        if(visibleKey!=null){try{nativeIsland.remove(visibleKey);}catch(Throwable t){module.error("Remove island",t);}visibleKey=null;}
        if(removedMessage&&pickupEntry!=null&&pickupKey!=null){
            // The message was the main island while the pinned pickup sat on the left.
            // Re-assert the pickup so it returns to the main slot instead of staying hidden.
            try{nativeIsland.show(pickupEntry,0);}catch(Throwable t){module.error("Restore pickup",t);}
        }
    }
    /**
     * A tap on the call pill should land on the app's live call page, including when the call
     * runs in a floating window. The call notification's own intent is the most faithful route;
     * when the app has withdrawn it, raising the task that holds the call is the next best thing.
     */
    void openCall(String pkg){
        PendingIntent pi=null;
        try{
            EntryStore.Entry<Intent> e=store.latestCall(pkg);
            if(e!=null)pi=e.payload.getParcelableExtra("click");
        }catch(Throwable t){module.error("Read call intent",t);}
        module.info("Call tap pkg="+pkg+" noticeIntent="+(pi!=null));
        if(pi!=null)try{
            nativeIsland.launch(pi,false);
            module.info("Call tap through the call notification");
            return;
        }catch(Throwable t){module.error("Call tap intent",t);}
        if(bringCallTaskToFront(pkg))return;
        try{
            Intent launch=context.getPackageManager().getLaunchIntentForPackage(pkg);
            if(launch!=null){
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                context.startActivity(launch);
                module.info("Call tap opened the app");
            }
        }catch(Throwable t){module.error("Call tap launch",t);}
    }

    /** REAL_GET_TASKS and REORDER_TASKS are granted to the island service, so this works. */
    private boolean bringCallTaskToFront(String pkg){
        try{
            ActivityManager am=(ActivityManager)context.getSystemService(Context.ACTIVITY_SERVICE);
            if(am==null)return false;
            java.util.List<ActivityManager.RunningTaskInfo> tasks=am.getRunningTasks(20);
            if(tasks==null)return false;
            for(ActivityManager.RunningTaskInfo task:tasks){
                android.content.ComponentName top=task.topActivity;
                if(top==null||!pkg.equals(top.getPackageName()))continue;
                java.lang.reflect.Method move=ActivityManager.class.getMethod("moveTaskToFront",int.class,int.class);
                move.invoke(am,task.id,0);
                module.info("Call tap raised task "+task.id+" top="+top.flattenToShortString());
                return true;
            }
            module.info("Call tap found no task for "+pkg+" among "+tasks.size());
        }catch(Throwable t){module.error("Raise call task",t);}
        return false;
    }

    void launch(EntryStore.Entry<Intent> e,boolean small){
        if(small){launchSmall(e);return;}
        PendingIntent pi=e.payload.getParcelableExtra("click");
        if(pi==null){android.widget.Toast.makeText(context,"此通知没有可打开的入口",android.widget.Toast.LENGTH_SHORT).show();return;}
        try{
            nativeIsland.launch(pi,small); // native SystemUI route handles keyguard and background launch privileges
            dismiss(e.key);
        }catch(Throwable t){module.error("Open notification",t);android.widget.Toast.makeText(context,small?"当前应用不支持小窗":"打开失败",android.widget.Toast.LENGTH_SHORT).show();}
    }
    private boolean current(EntryStore.Entry<Intent> e){
        EntryStore.Entry<Intent> active=store.active();
        return available()&&prefs.getBoolean("enabled",true)&&active!=null&&active.generation==e.generation&&active.key.equals(e.key);
    }
    private void launchSmall(EntryStore.Entry<Intent> e){
        final boolean direct=nativeIsland.consumeDirectSmall();
        if(launchingSmall||!current(e))return;
        final Intent request;
        try{request=nativeIsland.smallWindowRequest(e);}
        catch(Throwable t){nativeIsland.returnCardMotion();smallFailure(t);return;}
        launchingSmall=true;
        // Own this exact visual transaction: a late watchdog must never reset a replacement card.
        CardMotion baseMotion=direct?null:nativeIsland.currentCardMotion();
        final CardMotion motion=baseMotion!=null?baseMotion:nativeIsland.currentRowMotion();
        final boolean[] waiting={true};
        final boolean[] accepted={false},error={false};
        try{nativeIsland.animateSmallWindow(motion,()->{
                if(!waiting[0]||!current(e)||error[0])return;
                try{
                    nativeIsland.beginCardHandoff(motion,e.key);
                    nativeIsland.startSmallWindow(request);accepted[0]=true;
                    module.info("Native multiwindow handoff overlaps card transition");
                }catch(Throwable t){nativeIsland.abortCardHandoff(motion,e.key);error[0]=true;smallFailure(t);}
            },()->{
                if(!waiting[0])return;waiting[0]=false;launchingSmall=false;
                if(accepted[0]){
                    // The original UP has finished and the native task has already been requested.
                    // Remove the island even if the application changed focus during its transition.
                    if(current(e)){
                        try{nativeIsland.finishCardHandoff(motion,e.key,()->dismiss(e.key));}catch(Throwable t){nativeIsland.abortCardHandoff(motion,e.key);if(motion!=null)motion.reset();module.error("Finish card handoff",t);}
                    }else if(motion!=null)motion.reset();
                }else{
                    if(motion!=null)motion.reset();
                    if(current(e))try{show(e);hold(e);}catch(Throwable t){fail(t);}
                }
            });
        }catch(Throwable t){waiting[0]=false;if(motion!=null)motion.reset();launchingSmall=false;smallFailure(t);return;}
        // Notification replacement or native view detachment may cancel the visual transition.
        main.postDelayed(()->{
            if(!waiting[0])return;waiting[0]=false;
            if(accepted[0]&&current(e)){
                try{nativeIsland.finishCardHandoff(motion,e.key,()->dismiss(e.key));}catch(Throwable t){nativeIsland.abortCardHandoff(motion,e.key);if(motion!=null)motion.reset();module.error("Handoff cleanup",t);}
            }else if(motion!=null)motion.reset();
            launchingSmall=false;
        },2200);
    }
    private void smallFailure(Throwable t){
        module.error("Native multiwindow handoff failed",t);
        android.widget.Toast.makeText(context,"暂时无法打开小窗，请点击卡片进入应用",android.widget.Toast.LENGTH_SHORT).show();
    }
    Context context(){return context;}
    NativeIsland island(){return nativeIsland;}
    void callSwipeAway(){calls.dismissed();}
    void dismiss(String key){store.dismissConversation(key);hide();}
    void swipedAway(EntryStore.Entry<Intent> entry){
        if(entry!=null&&PickupCodes.isPickupKey(entry.key)){clearPickup();return;}
        // Native controller owns the dismissal animation. Only expire this generation;
        // keep fingerprints and unread counts, and never cancel the notification.
        if(entry!=null&&Objects.equals(visibleKey,entry.key)&&store.expire(entry.key,entry.generation)){
            ++alarmVersion;visibleKey=null;
            if(pickupEntry!=null&&pickupKey!=null){
                try{nativeIsland.show(pickupEntry,0);}catch(Throwable t){module.error("Restore pickup after swipe",t);}
            }
            module.info("Island dismissed by native swipe");
        }
    }
    void close(EntryStore.Entry<Intent> e){
        context.sendBroadcast(new Intent(Wire.COMMAND).setPackage(Wire.SYSUI).putExtra("op","cancel").putExtra("key",e.key));
        store.remove(e.key);hide();
    }
    private void fail(Throwable t){failed=true;hide();store.clear();module.error("Adapter disabled after failure",t);}
    void renderFailed(Throwable t){main.post(()->fail(t));}
}

