package com.joelau.notifyisland;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure parser for pickup-code notifications and SMS. No Android or notification access here. */
final class PickupCodes {
    static final String KEY_PREFIX="pickup:";
    /** A parcel that is waiting at a station but whose SMS carries no pickup number. */
    static final String WAITING="待取件";
    static final long TTL_MS=48L*60*60*1000;
    private static final Pattern STRONG=Pattern.compile(
            "取件码|取货码|提货码|取件号|取货号|提货号|柜机取件|驿站取件|快递柜取件|凭码取件|凭码领取|取件|快递已到|快递到达|快递到了|包裹已到|包裹到达|包裹到了|已到驿站|已到快递柜");
    private static final Pattern TOKEN=Pattern.compile(
            "(?<![0-9A-Za-z])("+
            "[0-9]{1,4}(?:-[0-9]{1,4}){1,3}"+
            "|[A-Za-z]-[0-9]{1,4}(?:-[0-9]{1,4}){1,2}"+
            "|[A-Za-z][0-9]{1,4}(?:-[0-9]{1,4}){1,2}"+
            "|[A-Za-z]{1,3}[0-9]{3,8}"+
            "|[0-9]{4,8}"+
            ")(?![0-9A-Za-z])");
    /**
     * Pickup point name, not just its brand. Real notices often say "幸福超市",
     * "小区北门便利店", "多多代收点" or "妈妈驿站"; capture the whole trade name so the
     * island title tells the user where to go, while the known-brand alternatives keep
     * short notices ("丰巢", "菜鸟") working.
     */
    /** Known station brands must win over a generic tail such as "特快专递已到菜鸟驿站". */
    private static final Pattern STATION_BRAND=Pattern.compile(
            "(菜鸟快递超市|菜鸟快递驿站|菜鸟驿站|菜鸟|丰巢智能柜|丰巢|兔喜生活|兔喜快递超市|兔喜|"
            +"驿收发|妈妈驿站|中邮驿站|极兔邻里|邻里驿站|韵达快递超市|喵站|快宝驿站|熊猫快收|小兵驿站)"
            +"(?:[（(][^）)]{1,12}[）)])?");
    private static final Pattern STATION=Pattern.compile(
            "(菜鸟驿站|菜鸟|丰巢智能柜|丰巢|兔喜生活|兔喜快递超市|兔喜|驿收发|妈妈驿站|中邮驿站|"
            +"极兔邻里|邻里驿站|韵达快递超市|喵站|快宝驿站|熊猫快收|小兵驿站|"
            +"[\\u4e00-\\u9fa5A-Za-z0-9·（）()\\-]{0,16}"
            +"(?:快递生活超市|快递超市|快递驿站|生活超市|便利店|小卖部|烟酒店|水果店|杂货店|"
            +"超市|驿站|代收点|服务站|服务点|营业部|快递柜|智能柜|快收点))"
            +"(?:[（(][^）)]{1,12}[）)])?");
    private static final Pattern CLEARED=Pattern.compile(
            "已取出|已取件|已领取|已签收|已失效|已过期|已取消|已作废|已使用|取件成功");
    private static final Pattern VERIFY=Pattern.compile("验证码|校验码|动态码|登录码|支付密码");
    private static final Pattern ARRIVAL=Pattern.compile(
            "已到|已到达|到达|到了|已放|已存放|存放在|放在|请取|可取|待取|领取|凭.{0,12}(?:手机号|运单号|取件)");

    static final class Match {
        final String code,station,courier; final boolean cleared;
        Match(String code,String station,boolean cleared,String courier){this.code=code;this.station=station;this.cleared=cleared;this.courier=courier;}
    }

    /** Known courier brands, keyed by the package that owns the notification when possible. */
    static String courierForPackage(String pkg){
        if(pkg==null)return null;
        if(pkg.equals("com.jingdong.app.mall")||pkg.startsWith("com.jd."))return "jd";
        if(pkg.startsWith("com.sf."))return "sf";
        if(pkg.startsWith("com.cainiao."))return "cainiao";
        if(pkg.startsWith("com.fengchao."))return "fengchao";
        if(pkg.startsWith("com.zto."))return "zto";
        if(pkg.startsWith("com.yto."))return "yto";
        if(pkg.startsWith("com.sto."))return "sto";
        if(pkg.startsWith("com.yunda."))return "yunda";
        if(pkg.startsWith("com.jt.")||pkg.startsWith("com.jtexpress"))return "jt";
        if(pkg.startsWith("com.deppon."))return "deppon";
        if(pkg.startsWith("com.ems."))return "ems";
        if(pkg.startsWith("com.chinapost."))return "chinapost";
        if(pkg.startsWith("com.tuxi."))return "tuxi";
        return null;
    }

    /** Preferred app package for a courier, so an SMS can borrow the installed app's official icon. */
    static String packageFor(String courier){
        if(courier==null)return null;
        return switch(courier){
            case "jd" -> "com.jingdong.app.mall";
            case "sf" -> "com.sf.activity";
            case "cainiao" -> "com.cainiao.wireless";
            case "fengchao" -> "com.fengchao.yidiantong";
            case "zto" -> "com.zto.assistant";
            case "yto" -> "com.yto.speed";
            case "sto" -> "com.sto.stoapp";
            case "yunda" -> "com.yunda.activity";
            case "jt" -> "com.jt.android";
            case "deppon" -> "com.deppon.app";
            case "ems" -> "com.chinapost.android";
            case "chinapost" -> "com.chinapost.android";
            case "tuxi" -> "com.tuxi.android";
            default -> null;
        };
    }

    private static String detectCourier(String title,String body,String alt,String pkg){
        String text=(title==null?"":title)+'\n'+(body==null?"":body)+'\n'+(alt==null?"":alt);
        String upper=text.toUpperCase(java.util.Locale.ROOT);
        // The delivery company named in the message is stronger evidence than the app that
        // happened to deliver the notification. A Cainiao locker notice for a ZTO parcel must
        // show ZTO, not Cainiao; likewise a JD parcel forwarded through a station app.
        String byText=detectCourierText(text,upper);
        if(byText!=null)return byText;
        String byPackage=courierForPackage(pkg);
        if(byPackage!=null&&!isStationPackage(byPackage))return byPackage;
        // Only when no delivery company is known, use the station brand artwork.
        String byStation=detectStationText(text,upper);
        if(byStation!=null)return byStation;
        return byPackage;
    }
    private static String detectCourierText(String text,String upper){
        if(text.contains("京东"))return "jd";
        if(text.contains("顺丰")||upper.contains("SF"))return "sf";
        if(text.contains("中通")||upper.contains("ZTO"))return "zto";
        if(text.contains("圆通")||upper.contains("YTO"))return "yto";
        if(text.contains("申通")||upper.contains("STO"))return "sto";
        if(text.contains("韵达")||upper.contains("YUNDA"))return "yunda";
        if(text.contains("极兔")||upper.contains("J&T"))return "jt";
        if(text.contains("德邦"))return "deppon";
        // EMS and ordinary China Post are separate brands, even when the same China Post
        // app delivers both notices. Express wording wins; a bare 邮政 fallback is the
        // ordinary green China Post emblem.
        if(upper.contains("EMS")||text.contains("特快专递")||text.contains("邮政特快")||text.contains("特快"))return "ems";
        if(text.contains("中国邮政")||text.contains("邮政"))return "chinapost";
        if(text.contains("菜鸟快递")||text.contains("菜鸟裹裹")||upper.contains("CAINIAO"))return "cainiao";
        return null;
    }
    private static boolean isStationPackage(String courier){
        return "cainiao".equals(courier)||"fengchao".equals(courier)||"tuxi".equals(courier);
    }
    private static String detectStationText(String text,String upper){
        if(text.contains("菜鸟"))return "cainiao";
        if(text.contains("丰巢")||upper.contains("FENGCHAO"))return "fengchao";
        if(text.contains("兔喜")||upper.contains("TUXI"))return "tuxi";
        if(text.contains("妈妈驿站")||text.contains("圆通妈妈"))return "yto";
        if(text.contains("韵达快递超市")||text.contains("韵达超市"))return "yunda";
        if(text.contains("中邮驿站"))return "chinapost";
        if(text.contains("极兔邻里")||text.contains("邻里驿站"))return "jt";
        if(text.contains("驿收发"))return "sf";
        if(text.contains("喵站"))return "sto";
        return null;
    }

    /** Two code-less notices can wait at different stations; key them by station. */
    static String keyFor(String code,String station){
        if(code==null)return null;
        if(WAITING.equals(code)&&station!=null&&!station.isBlank())
            return KEY_PREFIX+"wait:"+Integer.toHexString(station.trim().hashCode());
        return KEY_PREFIX+code;
    }
    static boolean isPickupKey(String key){return key!=null&&key.startsWith(KEY_PREFIX);}

    static Match parse(String title,String body,String alt,String label){
        String text=narrow((title==null?"":title)+'\n'+(body==null?"":body)+'\n'+(alt==null?"":alt));
        boolean named=STRONG.matcher(text).find();
        boolean placed=STATION.matcher(text).find();
        boolean cleared=CLEARED.matcher(text).find();
        // A removal notice often repeats only the code and "已取出", without saying "取件码".
        // It is still parsed; IslandHost only clears when this code matches the pinned one.
        if(!named&&!placed&&!cleared)return null;
        // A verification code is never a pickup code unless the text also names a pickup code.
        if(!named&&!placed&&VERIFY.matcher(text).find())return null;
        int bestScore=-1;String best=null;int bestPos=-1;
        Matcher token=TOKEN.matcher(text);
        while(token.find()){
            String candidate=token.group(1);
            if(!valid(candidate,text))continue;
            int distance=named?near(text,token.start(),token.end()):0;
            if(distance>42)continue;
            int score=(candidate.contains("-")?5:2)
                    +(candidate.replace("-","").length()>=6?2:0)
                    +(distance<=12?6:distance<=24?4:1)
                    +(STATION.matcher(text).find()?2:0);
            if(score>bestScore){bestScore=score;best=candidate;bestPos=token.start();}
        }
        String courier=detectCourier(title,body,alt,label);
        String station=null;
        Matcher brand=STATION_BRAND.matcher(text);
        if(brand.find())station=cleanStation(brand.group(1));
        else{
            Matcher sm=STATION.matcher(text);
            if(sm.find())station=cleanStation(sm.group(1));
        }
        if(station!=null&&station.length()>30)station=station.substring(0,30);
        if(cleared)return best==null?null:new Match(best,null,true,courier);
        if(best==null){
            // Arrival SMS from Pinduoduo/China Post often has only a waybill number and
            // "凭手机号或运单号取件". It is still a pinned pickup, but no code exists to show.
            if(VERIFY.matcher(text).find())return null;
            if(!named&&!ARRIVAL.matcher(text).find())return null;
            return new Match(WAITING,station,false,courier);
        }
        best=best.toUpperCase(java.util.Locale.ROOT);
        return new Match(best,station,false,courier);
    }

    private static String cleanStation(String station){
        if(station==null)return null;
        String s=station.trim().replaceAll("^[：:，,。；;\\s]+","");
        // Strip the carrier's sentence lead-in, but never turn "快递超市" into "超市".
        if(!(s.startsWith("快递超市")||s.startsWith("快递驿站")||s.startsWith("快递生活超市"))){
            s=s.replaceFirst("^(您的|你的)?(快递|包裹)(已经)?(已到达|已到|到达|到了|已放至|已放|放至|存放至|存放于|已存放在)?","");
        }
        for(String prefix:new String[]{"特快专递","特快","中国邮政","邮政快递","邮政","EMS",
                "已到达","已到","已放至","已放","放至","存放至","存放于","已存放在","到达","到了",
                "请到","请前往","前往","地址是","地址","位置","通知您","通知","在","于","到"}){
            while(s.startsWith(prefix)&&s.length()>prefix.length())s=s.substring(prefix.length()).trim();
        }
        s=s.replaceAll("^[：:，,。；;\\s]+","").replaceAll("[，,。；;\\s]+$","");
        if(s.length()>24)s=s.substring(0,24);
        return s.isEmpty()?null:s;
    }
    private static boolean valid(String candidate,String text){
        String digits=candidate.replace("-","").replaceAll("[A-Za-z]","");
        int n=digits.length();
        if(n<4||n>8)return false;
        // Never mistake a phone number, waybill, order number or date for a pickup code.
        if(digits.matches("1[3-9][0-9]{9}")||digits.length()>=10)return false;
        if(candidate.matches("20[0-9]{2}-[0-9]{1,2}-[0-9]{1,2}"))return false;
        if(candidate.matches("[0-9]{4}")&&text.matches("(?s).*\\b(19|20)[0-9]{2}\\s*年.*"))return false;
        return true;
    }

    private static int near(String text,int start,int end){
        int best=Integer.MAX_VALUE;
        Matcher kw=STRONG.matcher(text);
        while(kw.find()){
            int d=kw.start()>=end?kw.start()-end:start>=kw.end()?start-kw.end():0;
            if(d<best)best=d;
        }
        return best;
    }

    private static String narrow(String s){
        StringBuilder out=new StringBuilder(s.length());
        for(int i=0;i<s.length();i++){
            char c=s.charAt(i);
            if(c>='０'&&c<='９')c=(char)('0'+(c-'０'));
            else if(c=='－')c='-';
            else if(c=='：')c=':';
            else if(c=='\u00a0')c=' ';
            out.append(c);
        }
        return out.toString();
    }
}
