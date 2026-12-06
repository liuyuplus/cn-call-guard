# Notices

CN Call Guard includes offline seed data derived from these public datasets.

Mobile number location prefixes are derived from `pangongzi/phone`.

- Repository: https://github.com/pangongzi/phone
- License metadata: MIT, as declared in `composer.json`
- Source seed file kept in `data/phone_number_seed/`:
  - `phone.dat`

Incremental mainland mobile/area-code location & carrier mappings are derived from `google/libphonenumber`.

- Repository: https://github.com/google/libphonenumber
- License: Apache License 2.0
- Source seed files kept in `data/phone_number_seed/`:
  - `libphonenumber_86_geo.txt`
  - `libphonenumber_86_carrier.txt`

Spam labels, common service numbers, and MVNO prefixes are derived from `xdtianyu/PhoneNumber`.

- Repository: https://github.com/xdtianyu/PhoneNumber
- License: Apache License 2.0
- Source seed files kept in `data/phone_number_seed/`:
  - `marked.db`
  - `common.db`
  - `mvno.db`

The APK bundles a generated unified database:

```text
res/raw/cn_offline_seed.db
```

The original license text is bundled in the APK at:

```text
assets/licenses/PhoneNumber_LICENSE.txt
assets/licenses/Pangongzi_PHONE_LICENSE.txt
```

These files are used as first-version offline seed data. CN Call Guard does not copy the GPL-licensed CallerInfo application code.
