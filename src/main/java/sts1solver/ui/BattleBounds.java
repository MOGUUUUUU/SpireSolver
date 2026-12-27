package sts1solver.ui;

/**
 * Persist the player's preferred rectangle independently of the fitted rectangle. A right
 * sidebar borrows space from the main panel only until it closes, even if a setting is saved.
 * All measurements except scale() are in logical pixels.
 */
final class BattleBounds {
    static final int EDGE=8, MIN_WIDTH=560, MIN_HEIGHT=354;
    int preferredX=24, preferredY=24, preferredWidth, preferredHeight=440;
    int x,y,width,height;
    private int usableRight, usableBottom;
    private int startX, startY, startW, startH, savedX, savedY, savedW, savedH;
    private int sideAnchor=-1;

    static float scale(int width,int height,float gameScale) {
        float limit=Math.min(Math.max(1,width)/880f, Math.max(1,height)/600f);
        return Math.min(limit, Math.min(1.7f,Math.max(1f,gameScale)));
    }
    private static int clamp(int n,int min,int max) { return Math.max(min,Math.min(n,max)); }
    void reset() {
        preferredX=preferredY=24;
        preferredWidth=0;
        preferredHeight=440;
        sideAnchor=-1;
    }
    void fit(int screenW, int screenH, boolean collapsed, boolean side) {
        usableRight=screenW-EDGE-(side?BattleView.SIDE:0);
        usableBottom=screenH-EDGE;
        int requested=preferredWidth==0?clamp((int)(screenW*.58),MIN_WIDTH,820):preferredWidth;
        width=collapsed?520:clamp(requested,MIN_WIDTH,usableRight-EDGE);
        height=collapsed?152:clamp(preferredHeight,MIN_HEIGHT,usableBottom-EDGE);
        if(!side) sideAnchor=-1;
        x=clamp(sideAnchor<0?preferredX:sideAnchor,EDGE,usableRight-width);
        y=clamp(preferredY,EDGE,usableBottom-height);
    }
    void beginDrag() {
        startX=x; startY=y; startW=width; startH=height;
        savedX=preferredX; savedY=preferredY; savedW=preferredWidth; savedH=preferredHeight;
    }
    void drag(String handle,int dx,int dy,boolean side) {
        if("drag".equals(handle)) {
            int tx=clamp(startX+dx,EDGE,usableRight-startW);
            int ty=clamp(startY+dy,EDGE,usableBottom-startH);
            preferredX=tx==startX?savedX:tx;
            preferredY=ty==startY?savedY:ty;
            if(side) sideAnchor=tx;
        } else {
            if(!"bottom".equals(handle)) {
                int w=clamp(startW+dx,MIN_WIDTH,usableRight-startX);
                preferredWidth=w==startW?savedW:w;
                // Keep the left edge under the same pixel while pulling the right edge in.
                if(side) sideAnchor=startX;
            }
            if(!"right".equals(handle)) {
                int h=clamp(startH+dy,MIN_HEIGHT,usableBottom-startY);
                preferredHeight=h==startH?savedH:h;
            }
        }
    }
}
