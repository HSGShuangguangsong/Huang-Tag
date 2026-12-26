"""Firmware signing. The local key is never put in a release, APK, log or source file."""
import ctypes, getpass, os, sys
from ctypes import wintypes
from pathlib import Path
from cryptography.hazmat.primitives import serialization as ser
from cryptography.hazmat.primitives.asymmetric import ec
from deps import ROOT
KEY=ROOT/'.local'/'signing-key.dpapi'
PUBLIC=ROOT/'signer.der'
ANDROID=ROOT.parents[1]/'android/HuangTagApp/app/src/main/res/raw/huang_tag_signer.der'
def protect(data, encrypt):
    if os.name!='nt':raise RuntimeError('Windows DPAPI required for this key store')
    class Blob(ctypes.Structure):
        _fields_=[('n',wintypes.DWORD),('p',ctypes.POINTER(ctypes.c_ubyte))]
    buf=(ctypes.c_ubyte*len(data)).from_buffer_copy(data)
    src,dst=Blob(len(data),buf),Blob()
    fn=ctypes.windll.crypt32.CryptProtectData if encrypt else ctypes.windll.crypt32.CryptUnprotectData
    if not fn(ctypes.byref(src),None,None,None,None,1,ctypes.byref(dst)):
        raise ctypes.WinError()
    try: return ctypes.string_at(dst.p,dst.n)
    finally: ctypes.windll.kernel32.LocalFree(ctypes.cast(dst.p,ctypes.c_void_p))
def public_der(k):
    if not isinstance(k,ec.EllipticCurvePrivateKey) or not isinstance(k.curve,ec.SECP256R1):raise ValueError('P-256 required')
    return k.public_key().public_bytes(ser.Encoding.DER,ser.PublicFormat.SubjectPublicKeyInfo)
def store(k):
    der=public_der(k)
    if KEY.exists():raise RuntimeError('Key exists. Never overwrite a deployed key.')
    for p in [PUBLIC,ANDROID]:
        if p.exists() and p.read_bytes()!=der:raise RuntimeError(f'Mismatched key: {p}')
    KEY.parent.mkdir(parents=True,exist_ok=True)
    encrypted=protect(k.private_bytes(ser.Encoding.DER,ser.PrivateFormat.PKCS8,ser.NoEncryption()),True)
    with KEY.open('xb') as out:out.write(encrypted)
    for p in [PUBLIC,ANDROID]:
        p.parent.mkdir(parents=True,exist_ok=True)
        if not p.exists():p.write_bytes(der)
    get_key()
def get_key():
    k=ser.load_der_private_key(protect(KEY.read_bytes(),False),password=None)
    if PUBLIC.read_bytes()!=public_der(k):raise ValueError('Wrong signing key')
    return k
if __name__=='__main__':
    args=sys.argv[1:]
    if args==['init']:
        if KEY.exists() or PUBLIC.exists() or ANDROID.exists():raise SystemExit('Existing trust anchor. Restore its key instead of generating a new one.')
        store(ec.generate_private_key(ec.SECP256R1()))
        print('Signing key protected by current Windows account. Export an encrypted backup.')
    elif len(args)==2 and args[0]=='backup':
        password=getpass.getpass('Backup passphrase (12+ characters): ')
        if len(password)<12 or getpass.getpass('Repeat passphrase: ')!=password:raise SystemExit('Invalid passphrase')
        with Path(args[1]).open('xb') as file:
            file.write(get_key().private_bytes(ser.Encoding.PEM,ser.PrivateFormat.PKCS8,ser.BestAvailableEncryption(password.encode())))
        print('Encrypted backup created. Keep offline and separate from the update server.')
    elif len(args)==2 and args[0]=='restore':
        store(ser.load_pem_private_key(Path(args[1]).read_bytes(),password=getpass.getpass('Passphrase: ').encode()))
        print('Restored and checked against public key.')
    else:raise SystemExit('keys.py init | backup <file> | restore <file>')
