# Ημερολόγιο Αποφάσεων (AI Decision Log & Rationale)
**Μάθημα:** Τεχνολογίες Διαδικτύου (DIT 315) - Χαροκόπειο Πανεπιστήμιο  
**Ομάδα:** 2 Φοιτητές (Nikos, Demetris)  
**Έργο:** LEGOSYNC (Collaborative Group Lego Building Application)

---

## 1. Απόφαση 1: Pre-Launch AI Processing vs. Dynamic Real-Time AI Calls
- **Αρχική Σκέψη / Πρόταση:** Να καλείται ένα AI API (ή LLM) δυναμικά τη στιγμή που ξεκινάει το παιχνίδι (`Game Start`), ώστε να αναλύει τις οδηγίες εκείνη τη στιγμή και να κάνει τη διαίρεση των βημάτων σε πραγματικό χρόνο.
- **Κριτική Ομάδας & Απόφαση:**
  - **Γιατί ΟΧΙ δυναμικά στο Game Start:** 
    - Η κλήση AI σε πραγματικό χρόνο κατά τη διάρκεια του live classroom demo εισάγει απρόβλεπτες καθυστερήσεις (network latency, API rate limits, token timeouts) και μη ντετερμινιστική συμπεριφορά.
    - Στην αίθουσα με 10-20 ταυτόχρονους χρήστες, οποιαδήποτε καθυστέρηση ή αποτυχία του AI στο launch θα πάγωνε ολόκληρη την παρουσίαση.
  - **Τελικός Σχεδιασμός (Pre-Launch AI Processing):**
    - Η επεξεργασία από το AI γίνεται **πριν εκκινηθεί η εφαρμογή (Pre-Launch)**.
    - Το AI (δεν χρειάζεται να είναι offline, μπορεί να είναι οποιοδήποτε online LLM όπως Claude, ChatGPT, Gemini) αναλύει τη δομή του Lego set (σακούλες, βήματα, υποσυστήματα) και προ-υπολογίζει όλες τις πιθανές εκδοχές διαμοιρασμού για $1, 2, 3, 4$ και $5$ παίκτες, μαζί με τις μεταξύ τους εξαρτήσεις (dependencies).
    - Τα αποτελέσματα αποθηκεύονται σε αρχεία JSON (`data/<set_id>_plans.json`).
    - Όταν ο Master επιλέγει τον αριθμό των παικτών στο live demo, το σύστημα **τραβάει άμεσα** το έτοιμο σενάριο και μοιράζει τις οδηγίες ακαριαία, με μηδενική καθυστέρηση και 100% αξιοπιστία.

---

## 2. Απόφαση 2: Αποφυγή `BufferedReader` για Binary Payloads (Stream Mixing Bug)
- **Πού έκανε λάθος το AI:** Σε πρώιμη υλοποίηση socket reading, το AI χρησιμοποίησε `BufferedReader.readLine()` για την ανάγνωση των εντολών.
- **Το Πρόβλημα στο Δίκτυο:** 
  - Ο `BufferedReader` δεσμεύει εσωτερικό buffer (συνήθως 8192 bytes) από το TCP stream. 
  - Όταν το μήνυμα είναι text header (`200 ASSIGNED ... BYTES=26384\n`) που ακολουθείται αμέσως από raw binary PDF bytes, ο `BufferedReader` «καταπίνει» τα πρώτα 8KB του δυαδικού αρχείου PDF! Στη συνέχεια, όταν ο κώδικας καλεί ανάγνωση δυαδικών δεδομένων, το PDF είναι αλλοιωμένο (corrupted header).
- **Τελική Διόρθωση:**
  - Αντικαταστήσαμε τον reader με τον `ProtocolStream.readLine(DataInputStream in)`, ο οποίος διαβάζει byte-προς-byte μέχρι τον χαρακτήρα `\n`, αφήνοντας το raw binary payload ανέπαφο στο stream για την `DataInputStream.readFully()`.

---

## 3. Απόφαση 3: Hybrid UDP Discovery + TCP Session Control
- **Απόφαση:** 
  - Χρήση **UDP Broadcast (Port 9001)** με magic string `DISCOVER_LEGOSYNC` για μηδενικό configuration στην αίθουσα (zero-conf discovery). Ο server επιστρέφει το ενεργό TCP port και τη λίστα των active rooms.
  - Χρήση **TCP (Port 9000)** για αξιόπιστη μεταφορά των εντολών, real-time συγχρονισμό καταστάσεων και μεταφορά των PDF sub-manuals.
- **Εφεδρικός μηχανισμός (Fallback):**
  - Επειδή ορισμένα πανεπιστημιακά Wi-Fi ή hotspot routers μπλοκάρουν τα UDP broadcasts, προστέθηκε δυνατότητα άμεσης εισαγωγής IP στον client.

---

## 4. Απόφαση 4: Bonus Wireshark Lua Dissector (`legosync.lua`)
- **Απόφαση:** 
  - Αντί να βλέπουμε απλά TCP streams στο Wireshark, γράψαμε custom Lua dissector.
  - Αναγνωρίζει τις θύρες 9000 (TCP) και 9001 (UDP), αποκωδικοποιεί τα πεδία του πρωτοκόλλου (`legosync.command`, `legosync.room`, `legosync.status`, `legosync.pdf_len`), και εμφανίζει στο Wireshark καθαρά το label `LEGOSYNC`.
