# Third-Party References & Acknowledgments

`open-sk-power` is an independent project and is **not** affiliated with Sinilink.
No source code, icons, or assets were copied from the official Sinilink app, GPL-licensed repositories, or unlicensed repositories.

The following open-source repositories were consulted solely as protocol/register-map documentation references (all MIT or Apache-2.0):

| Repository | License | How Referenced |
|---|---|---|
| `alatekka/sk120-wifi-controller` | MIT | Register map documentation (`docs/REGISTERS.md`) and SK120 firmware observations |
| `donkilove/Sk150PowerSupplySDK` | MIT | Protocol documentation (`docs/references/sk120x-protocol.md`), `8888` external probe sentinel |
| `DIGIALLL/xy-sk120-esp-control` | MIT | Register verification notes (`docs/registers.md`), LVP/OVP read-only cautions |
| `MakAndJo/XY-SK120-Modbus-RTU-TTL` | MIT | Extended register definitions (`0x1F–0x2D`: MPPT, CP, BCH, BTF, CLOF, `0x25` factory reset warning) |
| `csvke/XY-SK120-Modbus-RTU-TTL` | MIT | Upstream SK120 Modbus register reference |
| `kbralten/device_protocols` | MIT | SK120X Modbus RTU register table reference |
| `xorza/xy-modbus` | MIT / Apache-2.0 | General XY-series Modbus framing background |
| `tinkering4fun/XY6020L-Modbus` | MIT | General XY-series protocol background |

## Runtime Libraries
- AndroidX Core, Activity Compose, Lifecycle, DataStore Preferences (Apache-2.0)
- Jetpack Compose & Material 3 (Apache-2.0)
- Kotlin Standard Library & Kotlinx Coroutines (Apache-2.0)
- JUnit 4 (Eclipse Public License 1.0, unit tests only)
