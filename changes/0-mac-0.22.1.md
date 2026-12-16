---
apps: [mac]
kind: fix
---
- **Update now if you follow a pump or read CareLink or Nightscout**: this version corrects missing, late and wrong
  readings, and what could stop Sukrara.
- **MiniMed through CareLink: below 40 and above 400 mg/dL are read.** Sukrara took them for no reading, so a very low alert
  stopped after 15 minutes. The card now shows *LO* or *HI*, and the alerts ring and repeat as with any sensor.
- **MiniMed: readings and boluses at their right time, each one once.** With the pump's clock a few minutes ahead,
  nothing came from CareLink; with it behind, everything came late.
- **A pump entry with a wrong date can't stop Sukrara any more**: one such entry could use up the memory at every start.
- **A Nightscout site's sensor error no longer rings as a very low**, and LibreLinkUp's low and high marks are read as *LO*
  and *HI*.
- **A low that replaces an old value rings at once**, also on this Mac when the person you follow has it.
- **One person's data no longer shows as another's.** A Medtrum pump could show its active insulin beside someone else's
  glucose: a pump now shows only beside its own person's, and Medtrum's isn't shown for now, because an EasyView account
  can't say whose it is. When you change the Nightscout site, Sukrara asks whether it's the same person's and keeps another
  person's history apart.
- **An old treatment keeps its day when you change its time.** It moved to today or yesterday before: check the day of
  older treatments whose time you changed.
- **Resetting the graph resets only the graph**: *Reset All Graph Settings…* also put your ranges, trend arrow and metrics
  back.
- **Easier to read**: active insulin and its rate ("0.57/h") fill their shape, the *Number of arrows* style has bigger
  arrows, and the active-insulin graph shows its first number after a gap.
- **Widget names that say what they show**: *Glucose and graph*, *Glucose only* and *Graph only*.
