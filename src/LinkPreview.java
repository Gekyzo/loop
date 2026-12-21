package io.github.gekyzo.loop;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.text.Html;
import java.io.*;
import java.net.*;
import java.util.regex.*;

final class LinkPreview {
    final String title;
    final Bitmap image;

    LinkPreview(String title,Bitmap image){
        this.title=title;
        this.image=image;
    }

    private static byte[] download(URL url,int limit)throws IOException{
        HttpURLConnection conn=(HttpURLConnection)url.openConnection();
        conn.setInstanceFollowRedirects(false);
        conn.setConnectTimeout(5000);
        conn.setReadTimeout(5000);
        conn.setRequestProperty("User-Agent","Loop/1.0");
        conn.setRequestProperty("Accept-Language","en-US");
        try{
            if(conn.getResponseCode()!=200)throw new IOException();
            try(InputStream in=conn.getInputStream()){
                ByteArrayOutputStream out=new ByteArrayOutputStream();
                byte[] buffer=new byte[8192];
                while(out.size()<limit){
                    int n=in.read(buffer,0,Math.min(buffer.length,limit-out.size()));
                    if(n<0)break;
                    out.write(buffer,0,n);
                }
                return out.toByteArray();
            }
        }finally{conn.disconnect();}
    }

    private static String meta(String html,String name){
        Matcher tag=Pattern.compile("(?i)<meta\\s+[^>]*?\\bproperty=[\"']og:"+name+"[\"'][^>]*>").matcher(html);
        if(!tag.find())return "";
        Matcher content=Pattern.compile("(?is)\\bcontent=([\"'])(.*?)\\1").matcher(tag.group());
        return content.find()?Html.fromHtml(content.group(2),Html.FROM_HTML_MODE_COMPACT).toString():"";
    }

    static LinkPreview load(File dir,String key)throws IOException{
        File cache=new File(dir,"ig-"+key.replace('/','-'));
        try(DataInputStream in=new DataInputStream(new FileInputStream(cache))){
            String title=in.readUTF();
            Bitmap image=BitmapFactory.decodeStream(in);
            if(image!=null)return new LinkPreview(title,image);
        }catch(IOException ignored){}
        String html=new String(download(new URL("https://www.instagram.com/"+key+"/"),1500000),"UTF-8");
        String title=Logic.instagramTitle(meta(html,"description"),meta(html,"title"));
        try{
            URL url=new URL(meta(html,"image"));
            if(!url.getProtocol().equals("https")||!url.getAuthority().matches("[a-zA-Z0-9.-]+\\.(cdninstagram\\.com|fbcdn\\.net)"))
                return new LinkPreview(title,null);
            byte[] data=download(url,4000000);
            BitmapFactory.Options opts=new BitmapFactory.Options();
            opts.inJustDecodeBounds=true;
            BitmapFactory.decodeByteArray(data,0,data.length,opts);
            opts.inJustDecodeBounds=false;
            opts.inSampleSize=1;
            while(Math.max(opts.outWidth,opts.outHeight)/opts.inSampleSize>512)opts.inSampleSize*=2;
            Bitmap image=BitmapFactory.decodeByteArray(data,0,data.length,opts);
            if(image!=null){
                try(DataOutputStream out=new DataOutputStream(new FileOutputStream(cache))){
                    out.writeUTF(title);
                    image.compress(Bitmap.CompressFormat.JPEG,85,out);
                }catch(IOException ignored){}
            }
            return new LinkPreview(title,image);
        }catch(IOException ignored){return new LinkPreview(title,null);}
    }
}
