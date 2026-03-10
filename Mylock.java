import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.LockSupport;

public class Mylock {
    AtomicBoolean flag=new AtomicBoolean(false);

    Thread owner=null;

//    Node head=new Node();
    AtomicReference<Node> head=new AtomicReference<>(new Node());
//    Node ntail=head;
    AtomicReference<Node> tail=new AtomicReference<>(head.get());
    void lock(){
//        if(flag.compareAndSet(false,true)){
//            System.out.println("线程"+Thread.currentThread().getName()+"获取锁成功");
//            owner=Thread.currentThread();
//            return;
//        }
        //不公平，加上上面的
        //公平，现在，只要线程申请锁，就加入列表，进行唤醒
//        公平锁逻辑是正确的，CAS 保证了真正的入队顺序是严格有序的。打印出来的顺序只是"视觉上的假象"。
        Node current=new Node();
        current.thread=Thread.currentThread();
        while(true){
            Node currentTail=tail.get();
            if(tail.compareAndSet(currentTail,current)){
                current.pre=currentTail;
                currentTail.next=current;
                System.out.println("线程"+Thread.currentThread().getName()+"加入等待队列");
                break;
            }
        }
        while(true){

            //唤醒头节点的下一个线程
            if(current.pre==head.get()&& flag.compareAndSet(false,true)){
                owner=Thread.currentThread();
                head.set(current);
                current.pre.next=null;
                current.pre=null;
                System.out.println("线程"+Thread.currentThread().getName()+"被唤醒锁成功");
                return;
            }
            LockSupport.park();

       }
    }
    void unlock(){
        if(owner!=Thread.currentThread()){
            throw new IllegalMonitorStateException("当前线程没有锁，不能解锁");
        }
       Node headNode=head.get();
        Node next=headNode.next;
        flag.set(false);
        if(next!=null){
            LockSupport.unpark(next.thread);
        }
    }

    class Node{
        Node pre;
        Node next;
        Thread thread;
    }

}

