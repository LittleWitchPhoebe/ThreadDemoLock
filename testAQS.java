import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantLock;

public class testAQS {

    public static void main(String[] args) throws InterruptedException {
        int[] cnt =new int[100];
        List<Thread> threads=new ArrayList<Thread>();
//        可重入锁
//        Lock lock=new ReentrantLock();
         Mylock mylock= new Mylock();
        for(int i=0;i<100;i++){
            threads.add(
                new Thread(()->{
                    mylock.lock();
                    for(int i1=0;i1<10;i1++){
                        cnt[0]--;
                    }
                    mylock.unlock();
                }));

        }
        for(Thread thread:threads){
            thread.start();
        }
        for(Thread thread:threads){
            thread.join();
        }
//        Thread.sleep(1000);
        System.out.println(cnt[0]);
    }
}
