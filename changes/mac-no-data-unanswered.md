---
apps: [mac]
kind: fix
---
- **No data rings when a source never answers**: with LibreLinkUp, Nightscout, CareLink or Juggluco on your network, *No
  data* used to wait for the first answer. If the service was down or refused the sign-in when Sukrara opened, when you went
  back to a source or when you picked another person, nothing ever rang. Now it rings 20 minutes later, or the time you
  chose.
- **A Keychain that can't be read** is no longer shown as a refused password. Sukrara says so and tries again by itself.
- **A clock that is behind is named**: when this Mac's clock is more than 5 minutes behind LibreLinkUp's or Nightscout's
  readings, the panel says so, with a button to the date and time settings.
