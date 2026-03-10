import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class testMutiThread {

    static class Account {
        private int balance;
        private final String name;
        private final int id;

        Account(String name, int initialBalance, int id) {
            this.name = name;
            this.balance = initialBalance;
            this.id = id;
        }

        public synchronized void deposit(int amount) {
            balance += amount;
        }

        public synchronized void withdraw(int amount) {
            balance -= amount;
        }

        public synchronized int getBalance() {
            return balance;
        }

        @Override
        public String toString() {
            return name + "($" + balance + ")";
        }

        void tranferMonry(Account account1,Account account2,int money) {
            Account first =account1.id<account2.id? account1:account2;
            Account second=account1.id<account2.id? account2:account1;
            synchronized (first) {
                synchronized (second) {
                    account1.withdraw(money);
                    account2.deposit(money);
                }
            }
        }
    }

    // ❌ 危险写法：先锁 from 再锁 to，两个线程反向转账时会死锁
//    static void transferDeadlock(Account from, Account to, int amount) {
//        synchronized (from) {
//            synchronized (to) {           // Thread-1 等 to 的锁，Thread-2 等 from 的锁 → 死锁
//                from.withdraw(amount);
//                to.deposit(amount);
//            }
//        }
//    }


    // ✅ 安全写法：用 identityHashCode 固定加锁顺序，永远先锁 id 小的
//    static void transferSafe(Account from, Account to, int amount) {
//        Account first  = from;
//        Account second = to;
//
//        if (System.identityHashCode(from) > System.identityHashCode(to)) {
//            first  = to;
//            second = from;
//        }
//
//        synchronized (first) {
//            synchronized (second) {
//                from.withdraw(amount);
//                to.deposit(amount);
//            }
//        }
//    }

    public static void main(String[] args) throws InterruptedException {
        Account alice = new Account("Alice", 10_000, 1);
        Account bob   = new Account("Bob",   10_000, 2);

        System.out.println("Before: " + alice + "  " + bob);

        int threadCount = 100;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);

        // 一半线程 Alice → Bob，另一半线程 Bob → Alice（故意制造竞争）
        for (int i = 0; i < threadCount; i++) {
            final boolean aliceToBob = (i % 2 == 0);
            executor.submit(()->{
                for(int j=0;j<100;j++) {
                 if (aliceToBob) bob.tranferMonry(alice, bob, 1);
                   else           alice.tranferMonry(bob, alice, 1);

                }
            });
            ;
        }

        executor.shutdown();
        while (!executor.isTerminated()) Thread.sleep(10);

        System.out.println("After:  " + alice + "  " + bob);
        System.out.println("Total:  $" + (alice.getBalance() + bob.getBalance())
                + "  (expected $20000)");
    }
}
