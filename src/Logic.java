package io.github.gekyzo.loop;

import java.time.*;
import java.util.*;
import java.util.regex.*;

class Logic {
    static String instagramKey(String text){
        Matcher m=Pattern.compile("(?i)https?://(?:(?:www|m)\\.)?instagram\\.com/(?:[\\w.]+/)?(p|reels?|tv)/([\\w-]{1,64})/?(?:[?#].*)?").matcher(url(text));
        return m.matches()?m.group(1).toLowerCase(Locale.ROOT).replace("reels","reel")+"/"+m.group(2):"";
    }
    static boolean genericTitle(String title){
        return title.isEmpty()||title.matches("(?i)(?:(?:www|m)\\.)?instagram(?:\\.com)?");
    }
    static String instagramTitle(String description,String title){
        String caption=description.trim().replaceFirst("(?s)^.*?:\\s*[\"“]","").replaceFirst("[”. \"]+$","");
        if(caption.isEmpty()||caption.matches(".* on \\w+ \\d+, \\d{4}.*")||caption.matches("(?is)([\\d,.]+ likes|Instagram).*"))
            caption=title.replaceFirst("(?i)^.*? on Instagram:\\s*","").replaceAll("^\"|\"$","").trim();
        if(genericTitle(caption)||caption.matches("(?i)log ?in • Instagram"))return "";
        String line=caption.trim().split("\\n|(?<=[.!?])\\s",2)[0];
        return line.substring(0,Math.min(90,line.length()));
    }
    // Stored category IDs are indexes. Append new categories to preserve existing saves.
    static final String[] categories={"Watch","Read","Try","Visit","Other","Study","Entertainment"};
    static final Pattern STUDY=Pattern.compile("(?iu)\\b(study|studying|course|courses|lecture|lectures|flashcards|coursera|udemy|khanacademy|edx|estudiar|curso|cursos|apuntes|lección|lecciones)\\b");
    static String url(String text){
        Matcher m=Pattern.compile("(?i)https?://[^\\s<>\"\\p{Z}]+").matcher(text);
        return m.find()?m.group().replaceFirst("[.,!?)]+$",""):"";
    }
    static int category(String text){
        // Explicit study intent takes precedence over the hosting site.
        if(STUDY.matcher(text).find())return 5;
        String[] cues={"imdb|netflix|youtube|youtu|film|movie|series|season|trailer|película|temporada",
            "article|book|medium|substack|read|wikipedia|libro|leer",
            "recipe|recipes|tutorial|diy|receta|recetas",
            "maps|restaurant|hotel|travel|visit|viaje|restaurante"};
        int result=Pattern.compile("(?iu)\\b(entertainment|music|spotify|concert|concerts|videogame|videojuego|entretenimiento|música|concierto)\\b").matcher(text).find()?6:4;
        for(int i=0;i<4;i++)if(Pattern.compile("(?iu)\\b("+cues[i]+")\\b").matcher(text).find()){
            if(result!=4)return 4;
            result=i;
        }
        return result;
    }
    static LocalDateTime next(LocalDateTime now, LocalDate sent, LocalDateTime earliest){
        return sent.equals(now.toLocalDate()) && earliest.toLocalDate().compareTo(sent)<=0
            ? sent.plusDays(1).atTime(9,0) : earliest;
    }
}
