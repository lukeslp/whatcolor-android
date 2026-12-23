# Third-party notices

What Color Is This? is released under the MIT License (see [LICENSE](LICENSE)). It uses the following material from other people. Each item keeps its own license.

## Data and images

- [color-name-list](https://github.com/meodai/color-names) 14.36.0 by David Aerne supplies 31,898 color names. The [MIT license](app/src/main/assets/www/colornames.LICENSE) accompanies the unchanged dataset.
- The leaf in the first screenshot comes from “My2leaves” by Khoney21, Wikimedia Commons, CC0 1.0.
- The [34 CIEDE2000 reference pairs](tests/fixtures/README.md) are numerical measurements published by Sharma, Wu and Dalal. They are used only in tests.

## Android build

The Gradle Wrapper, AndroidX AppCompat 1.6.1 and AndroidX WebKit 1.14.0 use the Apache License 2.0. See the [license texts](app/src/main/assets/third-party-notices.txt).

## Published methods

No code was copied for these. They are implemented from the published papers and values:

- CIEDE2000 color difference: G. Sharma, W. Wu, E. N. Dalal, "The CIEDE2000 color-difference formula" (2005).
- Color vision deficiency simulation: H. Brettel, F. Viénot, J. D. Mollon (1997).
- Colorblind-safe palette: the eight colors from B. Wong, "Points of view: Color blindness," Nature Methods (2011).
- OKLab and OKLCh: B. Ottosson (2020).
