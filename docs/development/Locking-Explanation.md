<div align="center">

# Database Concurrency & Locking Guide
**How WareHub Prevents Race Conditions and Overselling Using Pessimistic Locking**

</div>

---

## 1. The Real-Life Analogy: The Single-Person Warehouse Whiteboard

Imagine your warehouse has **100 Cameras** sitting on a shelf, and a whiteboard on the wall says: **`Cameras: 100`**.

Two warehouse workers, **Worker A** and **Worker B** walk up to the whiteboard at the **exact same millisecond** to ship out orders:
* Worker A needs to ship **10 cameras**.
* Worker B needs to ship **20 cameras**.

### Scenario A: Without Locking (The "Lost Update" Disaster)
1. Worker A looks at the board and sees **`100`**.
2. At the exact same moment, Worker B looks at the board and also sees **`100`**.
3. Worker A subtracts `10` in their head (`100 - 10 = 90`) and writes **`90`** on the board.
4. One millisecond later, Worker B subtracts `20` in their head (`100 - 20 = 80`) and erases Worker A's number to write **`80`**.
5. **The Disaster:** **30 cameras** left the building, but the whiteboard says **`80`** instead of **`70`**. Worker A's shipment vanished from the records—or worse, if only 15 cameras were left, both workers would think there was enough stock and **oversell** items you don't actually have.

### Scenario B: With Pessimistic Locking (The "Locked Door" Rule)
Now imagine we put the whiteboard inside a small room with a **single-person lock on the door**:
1. Worker A walks in first and **locks the door behind them** (`PESSIMISTIC_WRITE`).
2. Worker B arrives a split second later, tries the handle, sees it is locked, and **waits politely in line outside the door**.
3. Inside the room, Worker A reads **`100`**, subtracts `10`, writes **`90`**, and walks out—automatically **unlocking the door**.
4. Worker B now walks in, sees the updated number **`90`**, subtracts `20`, writes **`70`**, and walks out.
5. **The Result:** The whiteboard accurately shows **`70`**, zero updates are lost, and overselling is impossible.

---

## 2. Why Locking Is Implemented in This App

In a Spring Boot web server (Tomcat), every incoming API request runs on its own separate **thread**. When two users click **"Register Outbound"** or **"Register Inbound"** at the same time for the same product SKU:
* Without locking, both threads read the same `Inventory.quantity` value at the same time (a **Race Condition**).
* The second thread overwrites the first thread's stock calculation, corrupting inventory counts and allowing negative stock.

By locking the specific `Inventory` row during stock modifications (`InventoryService`, `InboundService`, and `OutboundService`), we force simultaneous requests for the **same SKU** to line up one by one—while requests for **different SKUs** continue running at full speed without blocking each other.

---

## 3. Line-by-Line Code Breakdown (`InventoryRepo.java`)

Here is the exact locking implementation from `InventoryRepo.java`:

```java
/**
 * Fetches an Inventory record and acquires a database-level PESSIMISTIC_WRITE lock.
 * Must be called inside an active @Transactional method; blocks other transactions
 * modifying this row until the current transaction commits (3s timeout).
 */
@Lock(LockModeType.PESSIMISTIC_WRITE)
@QueryHints({@QueryHint(name="jakarta.persistence.lock.timeout", value="3000")})
@Query("SELECT i FROM Inventory i WHERE i.sku = :sku")
Optional<Inventory> findAndLockBySku(@Param("sku") String sku);
```

### Dissecting Every Annotation:

1. **`@Query("SELECT i FROM Inventory i WHERE i.sku = :sku")`**
    * Normally, this runs a standard read query to find the product matching `:sku`.
2. **`@Lock(LockModeType.PESSIMISTIC_WRITE)`**
    * Tells JPA/Hibernate to append `FOR UPDATE` to the end of the SQL query (`SELECT * FROM inventory WHERE sku = ? FOR UPDATE`).
    * **What the database does:** PostgreSQL puts an exclusive write lock on **only that specific row**. Any other transaction trying to call `findAndLockBySku` (or `findAndLockById`) for that same SKU is paused in a queue until the first transaction finishes.
3. **`@QueryHints({@QueryHint(name="jakarta.persistence.lock.timeout", value="3000")})`**
    * Sets a **3-second (3,000 ms) stopwatch** for waiting threads.
    * If a thread waits in line longer than 3 seconds (for example, if a network hiccup slows down the first worker), the waiting thread stops waiting and throws a `PessimisticLockingFailureException` (which our `GlobalExceptionHandler` turns into a friendly `409 Conflict` telling the user to retry) instead of freezing your server forever.
4. **Why we still keep `findBySku` and `findById`:**
    * Read-only `GET` endpoints (like viewing the inventory table or generating reports) call normal `findBySku` / `findById` without `@Lock`. Locking read-only views would unnecessarily slow down the app for workers who are just browsing data.

### Crucial Rule: `@Transactional` Is Mandatory
A pessimistic lock **only works inside a method annotated with `@Transactional`**.
* `@Transactional` marks the start and end of the "room visit."
* The lock is acquired when `findAndLockBySku(...)` runs, and the database **automatically releases the lock** the exact millisecond the `@Transactional` method finishes and commits (or rolls back on error).

---

## 4. Pessimistic Locking vs. Optimistic Locking

When preventing race conditions in Spring Data JPA, developers choose between two strategies:

| Feature | Pessimistic Locking (`@Lock(PESSIMISTIC_WRITE)`) | Optimistic Locking (`@Version`) |
| :--- | :--- | :--- |
| **Core Mindset** | *"Assume conflicts WILL happen—lock the door before editing."* | *"Assume conflicts are RARE—let everyone edit, and check at the end if someone else changed it."* |
| **How It Works** | Uses database row locks (`SELECT ... FOR UPDATE`). Other threads wait in line until the lock opens. | Adds a `version` number column to the table. If two users read `version = 1`, the first saves `version = 2`, and the second fails with `OptimisticLockingFailureException`. |
| **What Happens to Concurrent Users?** | **Waits automatically** in a queue and succeeds once it's their turn (as long as stock is still available). | **Fails immediately** with an error, forcing the user (or custom retry code) to reload and submit again. |
| **Best Use Case** | **High-contention warehouse queues** (multiple scanners/workers hitting the exact same SKU simultaneously). | **Low-contention forms** (two managers rarely edit the exact same employee profile or product description at the exact same second). |

### Why WareHub Uses Pessimistic Locking
In a busy warehouse, multiple barcode scanners and shipping clerks frequently process the **same popular SKU** at the exact same time. With **Optimistic Locking**, 9 out of 10 workers scanning boxes simultaneously would get error popups telling them to resubmit. With **Pessimistic Locking**, all 10 requests line up cleanly in milliseconds, process in exact order, and only fail if the warehouse genuinely runs out of stock.

---

## 5. Golden Rule to Prevent Deadlocks

If a single transaction ever needs to lock **two** different `Inventory` rows at once (for example, when editing an outbound shipment to swap from `SKU-A` to `SKU-B`, or during a bulk Excel upload):
* **Always lock rows in a consistent order** (e.g., sorted alphabetically by `SKU` or ascending by `ID`).
* If Transaction 1 locks `SKU-A` then `SKU-B`, and Transaction 2 locks `SKU-B` then `SKU-A`, both will wait on each other forever (a **Deadlock**). Sorting them first guarantees both transactions always lock `SKU-A` first and `SKU-B` second.
