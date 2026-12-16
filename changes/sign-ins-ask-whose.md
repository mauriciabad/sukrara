---
apps: [android]
kind: fix
---
- **A sign-in never carries over to another person by itself**: after switching between your glucose and someone else's, the CareLink account you had signed in to went on being read, so your glucose and pump could show as theirs. LibreLinkUp did the same when the account followed one person. Sukrara now reads nothing until you say whose account it is. Someone else's glucose from another source asks whether it's the same person.
