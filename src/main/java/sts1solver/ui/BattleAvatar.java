package sts1solver.ui;

import com.badlogic.gdx.graphics.Pixmap;
import com.badlogic.gdx.graphics.Texture;
import com.badlogic.gdx.graphics.g2d.SpriteBatch;
import com.badlogic.gdx.utils.StreamUtils;
import java.io.IOException;
import java.io.InputStream;
import sts1solver.util.Log;

/** A separate sprite so animation never dirties or uploads the panel bitmap. */
final class BattleAvatar {
    static final int SIZE=72, FRAMES=20, FRAME_MS=90;

    enum Hero {
        IRONCLAD("angry","strike"), THE_SILENT("angry","acting"),
        DEFECT("question","accept"), WATCHER("angry","composed");

        final String failed, thinking, victory;
        Hero(String failure,String success) {
            String prefix="/spiresolver/avatars/"+name()+"_";
            failed=prefix+failure+".png";
            thinking=prefix+"thinking.png";
            victory=prefix+success+".png";
        }
        String clip(BattleView.State state) {
            if(!state.showAvatar || state.collapsed) return null;
            if("求解失败".equals(state.status)) return failed;
            if("已最优".equals(state.status) || (state.play && state.won && !state.settling)) return victory;
            return thinking;
        }
        static Hero find(String playerClass) {
            if(playerClass==null) return null;
            for(Hero hero:values()) if(hero.name().equals(playerClass)) return hero;
            return null; // Unknown mod character: do not impersonate a vanilla hero.
        }
    }

    static int left(int width) { return width-12-SIZE; }
    static int top(int height) { return height-103; }
    static int frame(long elapsed) { return (int)(Math.max(0,elapsed)/FRAME_MS%FRAMES); }

    private String clip;
    private Texture strip;
    private long started;

    void dispose() {
        if(strip!=null) strip.dispose();
        strip=null;
        clip=null;
    }

    void select(String next,long now) {
        if(java.util.Objects.equals(clip,next)) return;
        dispose();
        if(next==null) return;
        clip=next;
        started=now;
        try(InputStream in=BattleAvatar.class.getResourceAsStream(clip)) {
            if(in==null) throw new IOException("Missing sprite sheet");
            byte[] bytes=StreamUtils.copyStreamToByteArray(in);
            Pixmap pixels=new Pixmap(bytes,0,bytes.length);
            try {
                if(pixels.getHeight()!=SIZE || pixels.getWidth()!=SIZE*FRAMES)
                    throw new IOException("Unexpected sprite sheet size");
                strip=new Texture(pixels); // Nearest filtering preserves the pixel art.
            } finally {
                pixels.dispose();
            }
        } catch(IOException | RuntimeException e) {
            // A missing cosmetic asset must not interrupt automatic play.
            Log.warn("Cannot load battle avatar "+clip+": "+e);
        }
    }

    void draw(SpriteBatch batch,float x,float y,float scale,long now) {
        if(strip!=null) batch.draw(strip,x,y,SIZE*scale,SIZE*scale,
                frame(now-started)*SIZE,0,SIZE,SIZE,false,false);
    }
}
