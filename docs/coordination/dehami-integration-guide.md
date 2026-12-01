# Team Integration Guide – UDP Multicast Announcements (Dehami's Module)

**Author:** Dehami  
**Package:** `com.queueless.network`  
**Branch:** `feature/udp-multicast`

---

## 1. Summary of Completed Components

The UDP Multicast Announcement distribution layer is fully implemented, verified, and tested:

1. **`MulticastConfig`**:
   - Multicast group address: `230.0.0.1`
   - Multicast UDP port: `4446`
   - Default TTL: `1` (LAN segment scope)
   - Datagram buffer limit: `4096` bytes

2. **`AnnouncementType`**:
   - `TOKEN_CALLED`, `COUNTER_ASSIGNED`, `QUEUE_ANNOUNCEMENT`, `TOKEN_SERVED`, `TOKEN_SKIPPED`, `GENERAL_ANNOUNCEMENT`.

3. **`AnnouncementMessage`**:
   - Zero-dependency UTF-8 JSON serialization and deserialization.
   - Standardized fields: `tokenNumber`, `serviceId`, `counterId`, `timestamp`, `message`, `payload`.
   - Factory methods: `tokenCalled()`, `counterAssigned()`, `queueAnnouncement()`, `tokenServed()`, `tokenSkipped()`, `general()`.

4. **`MulticastPublisher`**:
   - Used by the server to publish announcements to the multicast group.
   - Convenience helper methods for each announcement type.

5. **`MulticastListener`**:
   - Background daemon thread for receiving datagrams.
   - Subscription filters: by type, service queue, or token number.
   - Multi-homed interface support with automatic IPv4 multicast detection.

6. **`CustomerClient` Integration**:
   - `subscribeToAnnouncements(Consumer<AnnouncementMessage>)`
   - `subscribeToTokenAnnouncements(tokenNumber, Consumer<AnnouncementMessage>)`
   - `subscribeToServiceAnnouncements(serviceId, Consumer<AnnouncementMessage>)`

---

## 2. Integration Tasks for Other Members

### 2.1 Tharusha – Central Server (`com.queueless.server`)

In `QueueLessServer` (or staff action handler):

1. **Instantiate Publisher:**
   ```java
   MulticastPublisher publisher = new MulticastPublisher();
   ```
2. **On `CALL_NEXT_TOKEN`:**
   When staff calls the next token, publish the event:
   ```java
   publisher.publishTokenCalled(serviceId, tokenNumber, counterId);
   ```
3. **On `MARK_TOKEN_SERVED` & `SKIP_TOKEN`:**
   ```java
   publisher.publishTokenServed(serviceId, tokenNumber, counterId);
   // or
   publisher.publishTokenSkipped(serviceId, tokenNumber, counterId, reason);
   ```
4. **On Server Shutdown:**
   ```java
   publisher.close();
   ```

### 2.2 Customer & Display Clients (`com.queueless.client` / `com.queueless.ui`)

1. **Listening in Customer App:**
   ```java
   CustomerClient client = new CustomerClient();
   client.joinQueue("Kamal", "REGISTRATION");
   client.subscribeToTokenAnnouncements("A015", announcement -> {
       System.out.println("YOUR TURN! " + announcement.getMessage());
   });
   ```
2. **Display Screen (Waiting Room Display):**
   ```java
   MulticastListener displayListener = new MulticastListener();
   displayListener.subscribe(AnnouncementType.TOKEN_CALLED, announcement -> {
       tvScreen.displayToken(announcement.getTokenNumber(), announcement.getCounterId());
   });
   displayListener.start();
   ```
