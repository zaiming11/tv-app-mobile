package cn.localvideo.mobile;

/** Resolve direction once: one finger controls only one setting until it lifts. */
final class VodSwipe {
    enum Kind { PENDING, SEEK, BRIGHTNESS, VOLUME }

    private final float x,y,width,height,slop;
    private boolean moved;
    private Kind kind=Kind.PENDING;

    VodSwipe(float x,float y,int width,int height,int slop){
        this.x=x;this.y=y;this.width=Math.max(1,width);this.height=Math.max(1,height);this.slop=slop;
    }

    Kind move(float atX,float atY){
        if(kind!=Kind.PENDING)return kind;
        float dx=Math.abs(atX-x),dy=Math.abs(atY-y);
        if(Math.max(dx,dy)<=slop)return kind;
        moved=true;
        if(dx>dy*1.25f)kind=Kind.SEEK;
        else if(dy>dx*1.25f)kind=x<width/2?Kind.BRIGHTNESS:Kind.VOLUME;
        return kind;
    }

    boolean isTap(){return !moved;}

    int seekTarget(int start,int duration,float atX){
        // Limit a full-width swipe to two minutes for finer control in long films.
        long target=start+Math.round((double)(atX-x)/width*Math.min(duration,120000));
        return (int)Math.max(0,Math.min(duration-1L,target));
    }

    float level(float start,float floor,float atY){
        return Math.max(floor,Math.min(1f,start+1.5f*(y-atY)/height));
    }
}
