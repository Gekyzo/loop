package io.github.gekyzo.loop;

import android.app.*;
import android.content.*;
import android.os.*;
import android.net.Uri;
import android.provider.Settings;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.json.*;
import static io.github.gekyzo.loop.Reminder.*;

public class Main extends Activity {
    static final int PAPER=0xfffffefa, FOREST=0xff165441, INK=0xff20221f, GREY=0xff676b66,
        SOFT=0xffeef2ec, LIME=0xffd8f6a0;
    static final int[] colors={0xffebe4ff,0xffdcecff,0xffffead6,0xffdef2db,SOFT,0xffffedaa,0xffffdfe9};
    LinearLayout root,body,results;
    int tab,filter=-1;
    boolean editing;
    int sortOrder;
    static final String[] sortLabels={"Date added ↓","Date added ↑","Next review"};
    String added(JSONObject x){
        return "Added "+Instant.ofEpochMilli(x.optLong("created")).atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("d MMM yyyy · HH:mm"));
    }
    String search="", pending="";
    LocalDateTime due;
    Button dateButton;
    static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("EEE, d MMM · HH:mm");
    int dp(int d){return Math.round(d*getResources().getDisplayMetrics().density);}
    void pad(View v,int h,int y){v.setPadding(dp(h),dp(y),dp(h),dp(y));}
    void bg(View v,int color,int r){
        GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(r));v.setBackground(g);
    }
    LinearLayout box(LinearLayout parent,boolean horizontal){
        LinearLayout l=new LinearLayout(this);
        l.setOrientation(horizontal?0:1);l.setGravity(Gravity.CENTER_VERTICAL);
        if(parent!=null)parent.addView(l,-1,-2);
        return l;
    }
    void gap(LinearLayout l,int d){l.addView(new Space(this),1,dp(d));}
    void fill(View v){v.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));}
    TextView text(LinearLayout l,String s,int size,int color){
        TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);
        t.setIncludeFontPadding(false);
        if(size>=16)t.setLetterSpacing(size>=22?-.032f:-.016f);
        if(size>=18)t.setTypeface(Typeface.DEFAULT_BOLD);
        l.addView(t,-2,-2);return t;
    }
    Button button(LinearLayout l,String s,int color,Runnable f){
        Button b=new Button(this);b.setText(s);b.setAllCaps(false);b.setTextSize(15);
        b.setStateListAnimator(null);b.setElevation(0);b.setMinWidth(0);b.setMinimumHeight(dp(48));pad(b,8,8);
        b.setTextColor(color==FOREST?Color.WHITE:FOREST);bg(b,color,16);
        b.setOnClickListener(v->f.run());
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);p.setMargins(dp(2),dp(4),dp(2),dp(4));
        if(l.getOrientation()==0){p.width=0;p.weight=1;}
        l.addView(b,p);return b;
    }
    EditText field(LinearLayout l,String value,String hint){
        EditText e=new EditText(this);e.setText(value);e.setHint(hint);e.setTextSize(16);
        e.setTextColor(INK);e.setHintTextColor(GREY);bg(e,SOFT,14);pad(e,14,13);
        l.addView(e,-1,-2);gap(l,10);return e;
    }
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    void page(String title){
        root.removeAllViews();
        ScrollView scroll=new ScrollView(this);
        if(this instanceof Capture){
            root.setGravity(Gravity.BOTTOM);
            root.setBackgroundColor(Color.TRANSPARENT);
            root.setOnClickListener(v->finish());
            scroll.setClickable(true);
            bg(scroll,PAPER,28);
            root.addView(scroll,-1,-2);
        }else root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
        body=box(null,false);pad(body,20,10);scroll.addView(body,-1,-2);
        header(title);gap(body,editing?16:2);
    }
    static final int[] icons={R.drawable.ic_watch,R.drawable.ic_read,R.drawable.ic_try,
        R.drawable.ic_visit,R.drawable.ic_other,R.drawable.ic_study,R.drawable.ic_entertainment};
    static final int[] covers={R.drawable.cover_watch,R.drawable.cover_read,R.drawable.cover_try,
        R.drawable.cover_visit,R.drawable.cover_other,R.drawable.cover_study,R.drawable.cover_entertainment};
    static final int[] inks={0xff5e4796,0xff265387,0xff974315,0xff32652b,GREY,0xff644400,0xff88234d};
    TextView summary;
    void icon(TextView v,int id,int size){
        android.graphics.drawable.Drawable d=getDrawable(id).mutate();
        d.setTint(v.getCurrentTextColor());
        d.setBounds(0,0,dp(size),dp(size));
        v.setCompoundDrawables(d,null,null,null);
        v.setCompoundDrawablePadding(dp(size==14?4:8));
    }
    void header(String title){
        LinearLayout row=box(body,true);
        TextView heading=text(row,title,editing?23:33,INK);fill(heading);
        ImageButton action=new ImageButton(this);
        action.setImageResource(editing?R.drawable.ic_close:R.drawable.ic_plus);
        action.setContentDescription(editing?"Close":"Add item");
        bg(action,0xffeeefea,24);
        row.addView(action,dp(44),dp(44));
        action.setOnClickListener(v->{if(editing)onBackPressed();else edit(new JSONObject());});
    }
    void navigation(String[] names){
        LinearLayout nav=box(root,true);pad(nav,16,10);nav.setBackgroundColor(0xfff4f5ef);
        int[] symbols={R.drawable.ic_today,R.drawable.ic_library,R.drawable.ic_completed};
        for(int i=0;i<names.length;i++){
            int j=i;
            LinearLayout cell=box(nav,false);fill(cell);cell.setGravity(Gravity.CENTER);
            ImageView image=new ImageView(this);image.setImageResource(symbols[i]);
            if(tab==i){bg(image,0xffd3ebcd,20);image.setColorFilter(FOREST);}
            pad(image,4,4);cell.addView(image,dp(54),dp(30));gap(cell,4);
            text(cell,names[i],12,INK);
            cell.setSelected(tab==i);
            cell.setOnClickListener(v->{tab=j;search="";filter=-1;home();});
        }
    }
    void filters(){
        HorizontalScrollView bar=new HorizontalScrollView(this);
        bar.setHorizontalScrollBarEnabled(false);body.addView(bar,-1,-2);
        LinearLayout strip=box(null,true);bar.addView(strip);
        for(int i=-1;i<Logic.categories.length;i++){
            int k=i;
            TextView chip=text(strip,i<0?"All":Logic.categories[i],14,i==filter?Color.WHITE:INK);
            pad(chip,14,9);
            GradientDrawable shape=new GradientDrawable();shape.setCornerRadius(dp(24));
            shape.setColor(i==filter?FOREST:PAPER);
            if(i!=filter)shape.setStroke(dp(1),0xffdddeda);
            chip.setBackground(shape);
            chip.setOnClickListener(v->{filter=k;home();});
            if(i==filter)bar.post(()->bar.scrollTo(Math.max(0,chip.getLeft()-dp(48)),0));
            strip.addView(new Space(this),dp(6),1);
        }
        gap(body,7);
        LinearLayout options=box(body,true);
        TextView name=text(options,tab==2?"Completed":"Saved items",15,INK);
        fill(name);name.setTypeface(Typeface.DEFAULT_BOLD);
        TextView sort=text(options,sortLabels[sortOrder],13,GREY);
        icon(sort,R.drawable.ic_sort,20);pad(sort,0,14);
        sort.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("Sort by")
            .setSingleChoiceItems(new String[]{"Date added · newest first","Date added · oldest first","Next review"},
                sortOrder,(dialog,i)->{
                    sortOrder=i;
                    sort.setText(sortLabels[i]);
                    dialog.dismiss();
                    render();
                }).show());
    }
    final java.util.concurrent.ExecutorService previews=java.util.concurrent.Executors.newSingleThreadExecutor();
    final java.util.concurrent.ExecutorService links=java.util.concurrent.Executors.newSingleThreadExecutor();
    final Map<String,String> linkTitles=new HashMap<>();
    final Map<String,List<Runnable>> waiting=new HashMap<>();
    final android.util.LruCache<String,LinkPreview> recent=new android.util.LruCache<>(8);
    void bindLink(String key,ImageView art,TextView title){
        if(key.isEmpty()||art==null)return;
        String original=title.getText().toString();
        Runnable show=()->{
            LinkPreview data=recent.get(key);
            if(data==null||!key.equals(art.getTag()))return;
            if(data.image!=null)art.setImageBitmap(data.image);
            if(!data.title.isEmpty()&&Logic.genericTitle(original)&&original.contentEquals(title.getText()))
                title.setText(data.title);
        };
        art.setTag(key);
        if(recent.get(key)!=null){show.run();return;}
        if(waiting.containsKey(key)){waiting.get(key).add(show);return;}
        waiting.put(key,new ArrayList<>(Collections.singletonList(show)));
        File dir=getCacheDir();
        links.execute(()->{
            LinkPreview result;
            try{result=LinkPreview.load(dir,key);}
            catch(IOException|RuntimeException e){result=new LinkPreview("",null);}
            LinkPreview data=result;
            runOnUiThread(()->{
                recent.put(key,data);
                linkTitles.put(key,data.title);
                for(Runnable callback:waiting.remove(key))callback.run();
            });
        });
    }
    ImageView cover(LinearLayout row,JSONObject x,int k,boolean hero){
        ImageView art=new ImageView(this);bg(art,SOFT,11);art.setClipToOutline(true);
        art.setScaleType(ImageView.ScaleType.CENTER_CROP);art.setImageResource(covers[k]);
        row.addView(art,dp(hero?90:78),dp(hero?120:104));
        row.addView(new Space(this),dp(hero?14:12),1);
        if(!x.has("image"))return art;
        String path=new File(getFilesDir(),x.optString("image")).getPath();
        previews.execute(()->{
            BitmapFactory.Options opts=new BitmapFactory.Options();opts.inJustDecodeBounds=true;
            BitmapFactory.decodeFile(path,opts);opts.inJustDecodeBounds=false;opts.inSampleSize=1;
            while(Math.max(opts.outWidth,opts.outHeight)/opts.inSampleSize>512)opts.inSampleSize*=2;
            Bitmap bmp=BitmapFactory.decodeFile(path,opts);
            if(bmp!=null)runOnUiThread(()->art.setImageBitmap(bmp));
        });
        return art;
    }
    String sourceName(JSONObject x){
        if(x.has("image"))return "Screenshot";
        String host=Uri.parse(Logic.url(x.optString("text"))).getHost();
        if(host==null)return "Note";
        if(host.startsWith("www."))host=host.substring(4);
        return host.equals("instagram.com")?"Instagram":host;
    }
    void section(String title){
        gap(results,21);
        text(results,title,17,INK).setTypeface(Typeface.DEFAULT_BOLD);
        gap(results,8);
    }
    void reviewRow(JSONObject x,int k,LocalDateTime date,boolean hero){
        gap(results,hero?18:10);
        LinearLayout card=box(results,false);
        bg(card,hero?0xff164f40:Color.WHITE,20);
        if(!hero)((GradientDrawable)card.getBackground()).setStroke(dp(1),0xffdee4d9);
        pad(card,13,12);
        LinearLayout row=box(card,true);
        ImageView art=cover(row,x,k,hero);
        LinearLayout info=box(row,false);fill(info);
        LinearLayout byline=box(info,true);
        TextView badge=text(byline,Logic.categories[k],12,inks[k]);
        bg(badge,colors[k],7);pad(badge,8,4);
        int secondary=hero?0xffd5e6db:GREY;
        TextView source=text(byline,sourceName(x),12,secondary);
        pad(source,7,0);fill(source);source.setSingleLine();source.setEllipsize(android.text.TextUtils.TruncateAt.END);
        gap(info,8);
        TextView title=text(info,x.optString("title"),hero?20:18,hero?Color.WHITE:INK);
        if(!x.has("image"))bindLink(Logic.instagramKey(x.optString("text")),art,title);
        String url=Logic.url(x.optString("text"));
        if(!url.isEmpty()){
            art.setContentDescription("Open "+Uri.parse(url).getHost());
            art.setOnClickListener(v->open(url));
        }
        title.setMaxLines(hero?4:3);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        gap(info,7);
        LocalDate day=date.toLocalDate(), today=LocalDate.now();
        if(tab!=2){
            String when=day.equals(today)?"Today":day.equals(today.plusDays(1))?"Tomorrow":
                date.format(DateTimeFormatter.ofPattern(day.getYear()==today.getYear()?"d MMM":"d MMM yyyy"));
            TextView time=text(info,when+date.format(DateTimeFormatter.ofPattern(" · HH:mm")),13,hero?Color.WHITE:FOREST);
            icon(time,R.drawable.ic_clock,15);
        }
        if(tab!=0&&x.has("created"))text(info,added(x),12,secondary);
        card.setOnClickListener(v->edit(x));
        String note=x.optString("note").trim();
        if(!note.isEmpty()){
            gap(card,10);
            TextView intent=text(card,note,14,secondary);
            intent.setMaxLines(3);intent.setEllipsize(android.text.TextUtils.TruncateAt.END);
        }
        gap(card,12);
        View line=new View(this);line.setBackgroundColor(hero?0xff407263:0xffe6ece5);
        card.addView(line,-1,dp(1));
        gap(card,8);
        LinearLayout actions=box(card,true);
        int foreground=hero?Color.WHITE:FOREST;
        action(actions,"Delete",0,Color.TRANSPARENT,hero?0xffffc5bc:0xff942d24,()->confirmDelete(x));
        action(actions,tab==2?"Reopen":"Snooze",0,Color.TRANSPARENT,foreground,()->snooze(x));
        if(tab!=2)action(actions,"Done",R.drawable.ic_check,hero?LIME:FOREST,hero?FOREST:Color.WHITE,()->complete(x));
    }
    void action(LinearLayout parent,String label,int id,int background,int foreground,Runnable onClick){
        LinearLayout group=box(parent,true);fill(group);bg(group,background,16);
        group.setGravity(Gravity.CENTER);group.setMinimumHeight(dp(48));
        TextView t=text(group,label,14,foreground);
        if(id!=0)icon(t,id,17);
        pad(t,4,6);
        group.setOnClickListener(v->onClick.run());
    }
    static void put(JSONObject x,String k,Object v){
        try{x.put(k,v);}catch(JSONException e){throw new IllegalArgumentException(e);}
    }
    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        root=box(null,false);root.setBackgroundColor(PAPER);
        setContentView(root);
        root.setOnApplyWindowInsetsListener((v,i)->{
            v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),
                i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());return i;
        });
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        if(this instanceof Capture){
            Intent intent=getIntent();
            if(!Intent.ACTION_SEND.equals(intent.getAction())){finish();return;}
            CharSequence shared=intent.getCharSequenceExtra(Intent.EXTRA_TEXT);
            String raw=shared==null?"":shared.toString().trim();
            String subject=intent.getStringExtra(Intent.EXTRA_SUBJECT);
            JSONObject x=new JSONObject();put(x,"text",raw);
            if(subject!=null)put(x,"title",subject);
            if(intent.getType()!=null&&intent.getType().startsWith("image/")){
                Object stream=intent.getParcelableExtra(Intent.EXTRA_STREAM);
                if(!(stream instanceof Uri)||!"content".equals(((Uri)stream).getScheme())){fail();return;}
                page("Saving preview…");
                new Thread(()->copy((Uri)stream,x)).start();
            }else if(raw.isEmpty())fail();else edit(x);
        }else home();
    }
    void fail(){toast("Cannot read this share. Please try sharing it again.");finish();}
    void copy(Uri uri,JSONObject x){
        String name=UUID.randomUUID()+".img";
        File file=new File(getFilesDir(),name);
        try{
            try(InputStream in=getContentResolver().openInputStream(uri);
                OutputStream out=new FileOutputStream(file)){
                byte[] bytes=new byte[32768];int n,total=0;
                while((n=in.read(bytes))!=-1){
                    total+=n;if(total>32*1024*1024)throw new IOException();
                    out.write(bytes,0,n);
                }
            }
            BitmapFactory.Options o=new BitmapFactory.Options();o.inJustDecodeBounds=true;
            BitmapFactory.decodeFile(file.getPath(),o);if(o.outWidth<=0)throw new IOException();
            runOnUiThread(()->{
                if(isFinishing()||isDestroyed()){file.delete();return;}
                pending=name;put(x,"image",name);edit(x);
            });
        }catch(Exception e){file.delete();runOnUiThread(this::fail);}
    }
    @Override protected void onDestroy(){
        if(!pending.isEmpty())deleteFile(pending);
        links.shutdownNow();previews.shutdownNow();super.onDestroy();
    }
    @Override protected void onResume(){
        super.onResume();
        if(!(this instanceof Capture)){
            Reminder.sync(this);
            if(!editing)home();
            Sync.start(this);
        }
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] grants){
        super.onRequestPermissionsResult(code,permissions,grants);
        Reminder.sync(this);
        if(enabled(this)&&editing)toast("Daily reminders enabled");
        if(!editing)home();
    }
    @Override public void onBackPressed(){
        if(!(this instanceof Capture)&&(editing||tab!=0)){if(!editing)tab=0;home();}
        else super.onBackPressed();
    }
    void configureSync(){
        LinearLayout form=new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        pad(form,22,10);
        String existing=prefs(this).getString("server","");
        EditText server=field(form,existing.isEmpty()?"https://loop.polarisworks.duckdns.org":existing,"HTTPS origin");
        server.setSingleLine();
        if (prefs(this).contains("sealed")) {
            new AlertDialog.Builder(this).setTitle("Signed in as "+prefs(this).getString("username",""))
                .setMessage(existing).setNegativeButton("Cancel",null)
                .setNeutralButton("Sign out",(d,i)->Sync.disconnect(this))
                .setPositiveButton("Sync now",(d,i)->Sync.start(this,true)).show();
            return;
        }
        EditText username=field(form,"","Username");
        username.setSingleLine();
        username.setAutofillHints(View.AUTOFILL_HINT_USERNAME);
        EditText password=field(form,"","Password");
        password.setInputType(129);
        password.setSaveEnabled(false);
        password.setAutofillHints(View.AUTOFILL_HINT_PASSWORD);
        new AlertDialog.Builder(this).setTitle("Sync with Loop web")
            .setMessage("Sign in and merge all items and screenshots with this server?")
            .setView(form).setNegativeButton("Cancel",null)
            .setPositiveButton("Sign in and merge",(d,i)->{
                String url=server.getText().toString().trim().replaceFirst("/+$","");
                if(!url.matches("https://[a-zA-Z0-9.-]+(:[0-9]+)?")){
                    toast("Enter an HTTPS origin");return;
                }
                Sync.login(this,url,username.getText().toString(),password.getText().toString());
                password.setText("");
            }).show();
    }
    void home(){
        editing=false;
        String[] names={"Today","Library","Completed"};
        page(names[tab]);
        if(tab==0){
            summary=text(body,"",13,GREY);
            button(body,"Sync with Loop web",SOFT,this::configureSync);
            if(!enabled(this))button(body,"Enable daily reminders",SOFT,this::permission);
        }else{
            EditText q=field(body,search,"Search titles, links and notes");
            q.setSingleLine();icon(q,R.drawable.ic_search,21);
            q.addTextChangedListener(new android.text.TextWatcher(){
                public void afterTextChanged(android.text.Editable e){search=e.toString();render();}
                public void beforeTextChanged(CharSequence s,int a,int b,int c){}
                public void onTextChanged(CharSequence s,int a,int b,int c){}
            });
            filters();
        }
        results=box(body,false);render();
        navigation(names);
    }
    void permission(){
        if(Build.VERSION.SDK_INT>=33&&!prefs(this).getBoolean("asked",false)){
            prefs(this).edit().putBoolean("asked",true).apply();
            requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},1);
        }else startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()));
    }
    void render(){
        results.removeAllViews();
        List<JSONObject> all=items(this);
        all.sort((a,b)->tab==0||sortOrder==2?a.optString("due").compareTo(b.optString("due")):
            (sortOrder==1?1:-1)*Long.compare(a.optLong("created"),b.optLong("created")));
        boolean upcoming=false;int count=0;
        if(tab==0){
            int reviews=0;
            for(JSONObject item:all)if(!item.optBoolean("done") &&
                !LocalDateTime.parse(item.optString("due")).toLocalDate().isAfter(LocalDate.now()))reviews++;
            summary.setText(LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d MMMM"))+" · "+reviews+" to review");
        }
        for(JSONObject x:all){
            if(x.optBoolean("done")!=(tab==2))continue;
            int k=x.optInt("cat",4);
            LocalDateTime date=LocalDateTime.parse(x.optString("due"));
            if(tab!=0){
                if(filter>=0&&filter!=k)continue;
                if(!(linkTitles.getOrDefault(Logic.instagramKey(x.optString("text")),"")+" "+x.optString("title")+" "+x.optString("text")+" "+x.optString("note")).toLowerCase(Locale.ROOT)
                    .contains(search.toLowerCase(Locale.ROOT)))continue;
            }else if(date.toLocalDate().isAfter(LocalDate.now())){
                if(upcoming)break;
                upcoming=true;if(count==0)section("All caught up");section("Up next");
            }
            boolean hero=tab==0&&!upcoming&&count==0;
            if(tab==0&&!upcoming&&count==1)section("Also today");
            reviewRow(x,k,date,hero);
            count++;
        }
        if(count==0){
            gap(results,30);text(results,tab==0?"Save something for later":"No matching items",21,INK);
            gap(results,8);text(results,tab==0?"Choose Share → Loop from your browser, Instagram or Photos. Or paste a link below.":"Try another search or category.",16,GREY);
        }
    }
    void snooze(JSONObject x){
        new AlertDialog.Builder(this).setTitle("Review again at 19:00")
            .setItems(new String[]{"Tomorrow","In three days","In a week"},(d,i)->{
                put(x,"due",LocalDate.now().plusDays(new int[]{1,3,7}[i]).atTime(19,0).toString());
                put(x,"done",false);save(x);
            }).show();
    }
    void complete(JSONObject x){
        put(x,"done",true);save(x);
    }
    void save(JSONObject x){
        if(!Sync.save(this,x,false)){
            toast("Storage error. Please try again.");return;
        }
        pending="";
        Sync.start(this);
        Reminder.sync(this);
        toast(x.optBoolean("done")?"Completed · Reopen from Completed":"Saved to Loop");
        if(this instanceof Capture)finish();else home();
    }
    void chooseTime(){
        new DatePickerDialog(this,(d,y,m,day)->new TimePickerDialog(this,(t,h,min)->{
            LocalDateTime v=LocalDateTime.of(y,m+1,day,h,min);
            if(!v.isAfter(LocalDateTime.now())){toast("Pick a future time");return;}
            due=v;dateButton.setText(DATE.format(due));
        },due.getHour(),due.getMinute(),true).show(),due.getYear(),due.getMonthValue()-1,due.getDayOfMonth()).show();
    }
    void open(String url){
        try{startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url).normalizeScheme()));}
        catch(ActivityNotFoundException|SecurityException ex){
            getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("Link",url));toast("Link copied");
        }
    }
    void image(String name){
        File f=new File(getFilesDir(),name);
        BitmapFactory.Options opts=new BitmapFactory.Options();opts.inJustDecodeBounds=true;
        BitmapFactory.decodeFile(f.getPath(),opts);opts.inJustDecodeBounds=false;
        while(Math.max(opts.outWidth,opts.outHeight)/Math.max(1,opts.inSampleSize)>2048)
            opts.inSampleSize=Math.max(1,opts.inSampleSize)*2;
        Bitmap bitmap=BitmapFactory.decodeFile(f.getPath(),opts);
        if(bitmap==null){text(body,"Preview unavailable",16,GREY);return;}
        ImageView preview=new ImageView(this);preview.setImageBitmap(bitmap);preview.setContentDescription("View shared image");
        body.addView(preview,-1,dp(180));gap(body,8);
        preview.setOnClickListener(v->{
            ImageView full=new ImageView(this);full.setAdjustViewBounds(true);full.setImageBitmap(bitmap);
            ScrollView sc=new ScrollView(this);sc.addView(full,-1,-2);
            new AlertDialog.Builder(this).setView(sc).setPositiveButton("Close",null).show();
        });
    }
    void edit(JSONObject x){
        editing=true;
        boolean fresh=!x.has("id"),done=x.optBoolean("done");
        page(fresh?"Save to Loop":"Item details");
        if(x.has("created"))text(body,added(x),13,GREY);
        LinearLayout preview=box(body,true);
        ImageView art=x.has("image")?null:cover(preview,x,x.optInt("cat",Logic.category(x.optString("text"))),false);
        preview.setVisibility(View.GONE);
        if(!x.has("image")&&!x.optString("text").isEmpty()){
            preview.setVisibility(View.VISIBLE);
            text(preview,sourceName(x),16,INK);
            gap(body,12);
        }
        String raw=x.optString("text"),url=Logic.url(raw);
        if(x.has("image"))image(x.optString("image"));
        if(!fresh&&!url.isEmpty())button(body,"Open · "+Uri.parse(url).getHost(),FOREST,()->open(url));
        boolean manual=fresh&&raw.isEmpty()&&!x.has("image");
        EditText source=field(body,raw,"Paste a link or type a note");
        if(!manual){
            source.setFocusable(false);source.setTextIsSelectable(true);source.setMaxLines(5);
            if(raw.isEmpty())source.setVisibility(View.GONE);
            else if(fresh){
                source.setVisibility(View.GONE);
                TextView link=text(body,"Show shared text",13,FOREST);
                link.setOnClickListener(v->{source.setVisibility(View.VISIBLE);link.setVisibility(View.GONE);});
                gap(body,8);
            }
        }
        String proposed=x.optString("title").trim();
        if(proposed.isEmpty()&&(!raw.isEmpty()||x.has("image")))proposed=suggest(raw);
        text(body,"Title",14,INK);gap(body,6);
        EditText title=field(body,proposed,"Title (optional)");
        bindLink(Logic.instagramKey(raw),art,title);
        text(body,"Category",15,GREY);
        int[] cat={x.optInt("cat",Logic.category(raw+" "+proposed))};
        boolean[] chosen={false};
        Button category=button(body,Logic.categories[cat[0]]+"  ▾",colors[cat[0]],()->{});
        category.setOnClickListener(v->new AlertDialog.Builder(this).setItems(Logic.categories,(d,i)->{
            cat[0]=i;chosen[0]=true;category.setText(Logic.categories[i]+"  ▾");bg(category,colors[i],16);
        }).show());
        if(manual)source.addTextChangedListener(new android.text.TextWatcher(){
            public void afterTextChanged(android.text.Editable e){
                String key=Logic.instagramKey(e.toString());
                preview.setVisibility(key.isEmpty()?View.GONE:View.VISIBLE);
                if(!key.equals(art.getTag())){
                    LinkPreview previous=recent.get(String.valueOf(art.getTag()));
                    if(previous!=null&&previous.title.contentEquals(title.getText()))title.setText("");
                    art.setTag(key);
                    art.setImageResource(covers[cat[0]]);
                    bindLink(key,art,title);
                }
                if(chosen[0])return;
                cat[0]=Logic.category(e.toString());category.setText(Logic.categories[cat[0]]+"  ▾");bg(category,colors[cat[0]],16);
            }
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
        });
        gap(body,8);
        text(body,"Why save this?",14,INK);gap(body,6);
        EditText note=field(body,x.optString("note"),"Add a note (optional)");
        due=fresh?LocalDate.now().plusDays(1).atTime(19,0):LocalDateTime.parse(x.optString("due"));
        if(!done){
            gap(body,10);text(body,"Remind me",15,GREY);
            dateButton=button(body,DATE.format(due),SOFT,this::chooseTime);
            text(body,"One daily summary. Untouched items return the next morning. Android may delay delivery.",13,GREY);
            if(!enabled(this))button(body,"Enable daily reminders",SOFT,this::permission);
        }
        gap(body,12);
        button(body,fresh?"Save item":"Save changes",FOREST,()->{
            String value=source.getText().toString().trim();
            if(value.isEmpty()&&!x.has("image")){toast("Add a link or note");return;}
            if(fresh&&!due.isAfter(LocalDateTime.now())){toast("Choose a future reminder");return;}
            String link=Logic.url(value);
            Runnable commit=()->{
                if(fresh){put(x,"id","item-"+UUID.randomUUID());put(x,"created",System.currentTimeMillis());}
                String name=title.getText().toString().trim();
                put(x,"title",name.isEmpty()?suggest(value):name);put(x,"text",value);
                put(x,"note",note.getText().toString());put(x,"cat",cat[0]);put(x,"due",due.toString());
                save(x);
            };
            if(fresh&&!link.isEmpty())for(JSONObject other:items(this))
                if(Logic.url(other.optString("text")).equals(link)){
                    new AlertDialog.Builder(this).setTitle("Already saved").setMessage(other.optString("title"))
                        .setPositiveButton("Save another",(d,i)->commit.run()).setNegativeButton("Cancel",null)
                        .setNeutralButton("Review existing",(d,i)->{
                            if(!pending.isEmpty()){deleteFile(pending);pending="";}
                            edit(other);
                        }).show();return;
                }
            commit.run();
        });
        if(!fresh){
            LinearLayout actions=box(body,true);
            button(actions,done?"Reopen":"Snooze",SOFT,()->snooze(x));
            if(!done)button(actions,"Mark done",LIME,()->complete(x));
            button(body,"Delete item",PAPER,()->confirmDelete(x));
        }
    }
    void confirmDelete(JSONObject x){
        new AlertDialog.Builder(this).setTitle("Delete permanently?")
            .setMessage("Delete this item on all synced devices?")
            .setNegativeButton("Cancel",null).setPositiveButton("Delete",(d,i)->{
                if(!Sync.save(this,x,true)){toast("Delete failed");return;}
                Sync.start(this);
                if(x.has("image"))deleteFile(x.optString("image"));
                Reminder.sync(this);if(this instanceof Capture)finish();else home();
            }).show();
    }
    String suggest(String s){
        String url=Logic.url(s),caption=s.replace(url,"").trim();
        if(!caption.isEmpty())return caption.split("\n",2)[0].substring(0,Math.min(90,caption.split("\n",2)[0].length()));
        if(!url.isEmpty()&&Uri.parse(url).getHost()!=null)return Uri.parse(url).getHost();
        return "Screenshot · "+LocalDate.now();
    }
}
