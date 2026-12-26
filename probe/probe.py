"""Probe dell'account Urmet CallMe: login cloud -> sipdata -> get_my_devices.

Legge URMET_EMAIL / URMET_PASSWORD da probe/.env (mai committato).
Stampa la struttura con i segreti mascherati; i dati completi vanno in
probe/out/*.json (git-ignored) solo se passi --save.
"""
import base64, json, os, re, sys, urllib.parse, urllib.request, http.cookiejar

BASE = "https://www.cloud.urmet.com"
# Costante pubblica dello schema XOR dell'app (UrmetCrypto), verificata in classes3.dex
STATIC_KEY = bytes([25,34,242,185,102,22,241,144,0,255,255,169,97,68,79,139,
                    229,63,246,35,155,215,224,116,202,127,236,71,55,175,192,232])


def load_env():
    p = os.path.join(os.path.dirname(__file__), ".env")
    env = {}
    for line in open(p, encoding="utf8"):
        line = line.strip()
        if line and not line.startswith("#") and "=" in line:
            k, v = line.split("=", 1)
            env[k.strip()] = v.strip().strip('"')
    return env


def decrypt(blob: bytes) -> bytes:
    body, masked = blob[:-32], blob[-32:]
    key = bytes(m ^ s for m, s in zip(masked, STATIC_KEY))
    return bytes(b ^ key[i % 32] for i, b in enumerate(body))


def mask(v, key=""):
    safe = {"uid_type", "call_type", "vds_types", "device_type", "type", "realm",
            "currentSipCredentialsType", "channel_number", "flags"}
    if isinstance(v, dict):
        return {k: mask(x, k) for k, x in v.items()}
    if isinstance(v, list):
        return [mask(x, key) for x in v]
    if isinstance(v, str):
        return v if key in safe else f"<str:{len(v)}>"
    return v


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *a, **k):
        return None


def main():
    env = load_env()
    jar = http.cookiejar.CookieJar()
    op = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(jar), NoRedirect)
    op.addheaders = [("User-Agent", "UrmetCallForwarding-Android")]

    def call(path, data=None):
        req = urllib.request.Request(BASE + path, data=data)
        try:
            r = op.open(req, timeout=20)
            return r.status, r.read()
        except urllib.error.HTTPError as e:
            return e.code, e.read()

    body = urllib.parse.urlencode({"httpd_username": env["URMET_EMAIL"].strip(),
                                   "httpd_password": env["URMET_PASSWORD"].strip()}).encode()
    st, _ = call("/tool/index.php", body)
    print("login HTTP", st)
    st, raw = call("/tool/multiapi/private/userdata/callme-sdk/sipdata")
    print("sipdata HTTP", st)
    sip = json.loads(decrypt(base64.b64decode(re.sub(rb"\s+", b"", raw))))
    print("sipdata (masked):", json.dumps(mask(sip), indent=2))
    st, raw = call("/tool/callmeapi/private/get_my_devices?pn-type=android&pn-token=no_android_push_token")
    print("get_my_devices HTTP", st)
    dev = json.loads(raw)
    print("devices (masked):", json.dumps(mask(dev), indent=2))
    if "--save" in sys.argv:
        os.makedirs(os.path.join(os.path.dirname(__file__), "out"), exist_ok=True)
        json.dump(sip, open(os.path.join(os.path.dirname(__file__), "out", "sipdata.json"), "w"), indent=2)
        json.dump(dev, open(os.path.join(os.path.dirname(__file__), "out", "devices.json"), "w"), indent=2)


if __name__ == "__main__":
    main()
