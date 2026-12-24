---
apps: [android]
kind: fix
---
- **An alarm keeps your glucose off the lock screen when you turned that off** (Settings › Status bar, *On the lock
  screen*). Its notification showed the value there for the ten seconds it rings; now a locked phone says which alert it
  is, without the value or whose it is, as long as Android hides sensitive notifications there (#370).
