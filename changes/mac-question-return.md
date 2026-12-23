---
apps: [mac]
kind: fix
---
- **Return no longer answers a question that can't be undone.** *Is it the same person?* for a Nightscout site and *Copy Their Settings…* took
  Return as a yes. Now Return and Escape both cancel, and Escape also closes *Keep following…?* and the question about whose pump it is.
- **Return no longer logs a dose twice.** *Already logged by the pen?* and *Already given by your pump?* took Return as *Log Anyway*.
  Now Return and Escape both cancel, and what you typed stays.
