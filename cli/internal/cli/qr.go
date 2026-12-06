package cli

import (
	"net/url"
	"strings"

	"rsc.io/qr"
)

// pairingURL is what the app scans to set itself up: the server, the token and the token's name.
func pairingURL(server, token, name string) string {
	q := url.Values{}
	q.Set("server", server)
	q.Set("token", token)
	q.Set("name", name)
	return "linkrot://add?" + q.Encode()
}

// qrQuiet is the light border around the code, in modules. The standard asks for 4; 2 scans fine on a screen and keeps
// the code small in a terminal.
const qrQuiet = 2

// renderQR draws text as a QR code with half blocks, two rows of modules per line. On a terminal (ansi) it sets black on
// white itself, so it scans on a dark theme and a light one. Without colors it draws the light modules, which reads as a
// normal code on a dark background, the usual terminal.
func renderQR(text string, ansi bool) (string, error) {
	code, err := qr.Encode(text, qr.M)
	if err != nil {
		return "", err
	}
	dark := func(x, y int) bool {
		x, y = x-qrQuiet, y-qrQuiet
		return x >= 0 && y >= 0 && x < code.Size && y < code.Size && code.Black(x, y)
	}
	size := code.Size + 2*qrQuiet
	var b strings.Builder
	for y := 0; y < size; y += 2 {
		if ansi {
			b.WriteString("\x1b[30;107m")
		}
		for x := range size {
			top, bottom := dark(x, y), y+1 < size && dark(x, y+1)
			if !ansi { // the light modules are drawn
				top, bottom = !top, y+1 < size && !bottom
			}
			switch {
			case top && bottom:
				b.WriteString("█")
			case top:
				b.WriteString("▀")
			case bottom:
				b.WriteString("▄")
			default:
				b.WriteString(" ")
			}
		}
		if ansi {
			b.WriteString("\x1b[0m")
		}
		b.WriteString("\n")
	}
	return b.String(), nil
}
