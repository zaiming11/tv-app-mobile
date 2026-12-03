package cn.localvideo.mobile;

public final class VodSwipeTest {
    public static void main(String[] args){
        VodSwipe swipe=new VodSwipe(100,200,1000,400,8);
        check(swipe.move(106,196)==VodSwipe.Kind.PENDING&&swipe.isTap(),"tap jitter");
        check(swipe.move(140,160)==VodSwipe.Kind.PENDING&&!swipe.isTap(),"diagonal drag is not a tap");
        check(swipe.move(115,100)==VodSwipe.Kind.BRIGHTNESS,"left half changes brightness");
        check(swipe.move(900,205)==VodSwipe.Kind.BRIGHTNESS,"does not change action when crossing the middle");
        check(swipe.level(.5f,.05f,400)==.05f,"brightness safety minimum");
        check(swipe.level(.9f,.05f,100)==1f,"brightness maximum");

        swipe=new VodSwipe(500,200,1000,400,8);
        check(swipe.move(499,230)==VodSwipe.Kind.VOLUME,"right half changes volume");
        check(swipe.level(.4f,0,400)==0,"can mute media");
        check(swipe.level(.5f,0,100)>.5f,"up increases a level");
        check(swipe.level(.5f,0,300)<.5f,"down decreases a level");

        swipe=new VodSwipe(500,200,1000,400,8);
        check(swipe.move(650,210)==VodSwipe.Kind.SEEK,"horizontal swipe from either half seeks");
        check(swipe.seekTarget(30000,60000,750)==45000,"right seeks forward");
        check(swipe.seekTarget(30000,60000,250)==15000,"left seeks backward");
        check(swipe.seekTarget(300000,600000,750)==330000,"long movie sensitivity cap");
        check(swipe.seekTarget(2000,60000,250)==0,"clamp to start");
        check(swipe.seekTarget(59000,60000,750)==59999,"clamp before end");
        System.out.println("VodSwipeTest passed");
    }
    private static void check(boolean condition,String message){if(!condition)throw new AssertionError(message);}
}
