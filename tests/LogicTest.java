package io.github.gekyzo.loop;

import java.time.*;

public class LogicTest {
    public static void main(String[] args) {
        assert Logic.url("Here: https://example.org/a?b=1&c=2 more").equals("https://example.org/a?b=1&c=2");
        assert Logic.url("javascript:alert(1)").isEmpty();
        assert Logic.category("https://www.imdb.com/title/tt1234/")==0;
        assert Logic.category("Nueva película")==0;
        assert Logic.category("https://en.wikipedia.org/wiki/Art")==1;
        assert Logic.category("pasta recipe")==2;
        assert Logic.category("https://maps.app.goo.gl/abc")==3;
        assert Logic.category("https://instagram.com/p/abc")==4;
        assert Logic.category("movie book")==4;
        assert Logic.categories[4].equals("Other");
        assert Logic.categories[5].equals("Study");
        assert Logic.category("https://www.coursera.org/learn/java")==5;
        assert Logic.category("Curso de inglés https://youtube.com/watch?v=abc")==5;
        assert Logic.category("Study notes")==5;
        assert Logic.category("of courseware")==4;
        assert Logic.categories[6].equals("Entertainment");
        assert Logic.category("https://open.spotify.com/track/abc")==6;
        assert Logic.category("music book")==4;
        LocalDate d=LocalDate.of(2026,12,21);
        LocalDateTime now=d.atTime(19,0);
        assert Logic.next(now,d,now.minusDays(1)).equals(d.plusDays(1).atTime(9,0));
        assert Logic.next(now,d,now.plusHours(1)).equals(d.plusDays(1).atTime(9,0));
        assert Logic.next(now,d,now.plusDays(1)).equals(now.plusDays(1));
        assert Logic.next(now,d.minusDays(1),now.plusMinutes(5)).equals(now.plusMinutes(5));
        assert Logic.instagramKey("https://www.instagram.com/reel/Ab_-2/?igsh=abc").equals("reel/Ab_-2");
        assert Logic.instagramKey("Post https://instagram.com/user/p/Abc/").equals("p/Abc");
        assert Logic.instagramKey("https://instagram.com.evil.com/p/abc").isEmpty();
        assert Logic.instagramKey("https://instagram.com/profile/").isEmpty();
        assert Logic.instagramTitle("12 likes, 4 comments - user: \"A recipe! Try it.\"","").equals("A recipe!");
        assert Logic.instagramTitle("","User on Instagram: \"Hello\"").equals("Hello");
        assert Logic.instagramTitle("","Login • Instagram").isEmpty();
        assert Logic.genericTitle("www.instagram.com");
        assert !Logic.genericTitle("My recipe");
        System.out.println("31 checks passed");
    }
}
