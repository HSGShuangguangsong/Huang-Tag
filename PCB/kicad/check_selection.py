"""Audit Huang-Tag R1.2D against the Chinese LCSC product pages.
Offline: python check_selection.py
New snapshot: python check_selection.py --refresh [--cache-dir <saved product HTML directory>]
Store just part fields. Never include transient download credentials or page cookies.
"""
import argparse
import csv
import json
import re
from datetime import datetime, timedelta, timezone
from pathlib import Path
from urllib.request import urlopen
from collections import Counter
import io

HERE = Path(__file__).resolve().parent
PCB = HERE.parent
MANIFEST = HERE/'verification'/'parts.json'
CART = PCB/'HuangTag_LCSC.csv'
SPECS = {
    'U1': ('QFN-28(4x4)', []),
    'Y1': ('SMD3225-4P', ['32MHz','12pF','±10ppm','30Ω']),
    'C9': ('0402', ['100nF','±10%','16V','X7R']),
    'L1': ('0603', ['10uH','400mA','550mΩ']),
    'L2': ('SMD,3x3mm', ['100uH','230mA','290mA','3.718Ω','磁胶屏蔽电感']),
    'Q1': ('SOT-23', ['30V','5.7A','48mΩ@2.5V']),
    'D1': ('SOD-123', ['22V','500mW']),
    'R1': ('0402', ['100kΩ','±1%']),
    'C1': ('0603', ['22uF','6.3V','X5R']),
    'C3': ('0402', ['4.7uF','10V','X5R']),
    'C4': ('0402', ['1uF','25V','X5R']),
    'C6': ('0402', ['0Ω']),
    'BT1': ('-', ['CR2032']),
    'PZ1': ('-', [])
}
LABELS = {'Top':'正面 SMT','Bottom':'背面扣片，单面方案手焊','Manual':'前壳 Ø15.4 mm 槽，红线 PZ1.1 PZ+，黑线 PZ1.2 PZ−，单独采购手焊'}
FIELDS = ['立创编号','厂家型号','品牌','位号','每板数量','商城销售单位含件数','五板裸料采购数量(件)','商城可售件数快照',
          '核对时间(北京时间)','规格','KiCad 封装','装配','立创商品页','规格书','本体限高(mm)','规格书PDF页','高度核对依据','嘉立创EDA封装']


def require(condition,reason):
    if not condition:
        raise ValueError(reason)


def get_page(p,cache):
    code = p['lcsc']
    if cache:
        path = cache/(code+'.html')
        data = path.read_bytes()
        stamp = datetime.fromtimestamp(path.stat().st_mtime, timezone(timedelta(hours=8)))
    else:
        with urlopen(p.get('verified_url',p['product_url']),timeout=20) as res:
            data = res.read()
        stamp = datetime.now(timezone(timedelta(hours=8)))
    match = re.search(rb'<script id="__NEXT_DATA__"[^>]*>(.*?)</script>',data,re.S)
    require(match,code+' missing structured product data')
    web = json.loads(match[1])['props']['pageProps']['webData']
    raw = web['productRecord']
    require(raw['productCode']==code and raw['productModel']==p['mpn'],code+' part changed')
    require(web['brandVO']['brandName']==p['vendor'],code+' manufacturer changed')
    require(p['product_url'].endswith('/'+str(raw['productId'])+'.html'),code+' wrong product id')
    p.update(checked_at=stamp.isoformat(timespec='seconds'),product_id=raw['productId'],
             package=raw['encapsulationModel'],stockNumber=raw['stockNumber'],
             totalStockNumber=web['totalStockNumber'],smtStockNumber=web.get('smtStockNumber'),
             sale_unit=raw['theRatio'], min_units=raw['minBuyNumber'],
             catalog=web['currentCatalog']['catalogName'],
             parameters={k['parameterName']:k['parameterValue'] for k in web.get('paramList') or []})
    require(raw['hasStockNow']=='yes',code+' absent from stock')
    # The descriptive parameters for U1 and PZ1 come from their linked manufacturer drawings.
    if code=='C56374388':
        require(web['pdfFileDetailVO']['fileUrl'] in p['specification'],'PZ1 drawing changed')
    verify(p)


def verify(p):
    ref = p['refs'].split(',')[0]
    code = p['lcsc']
    package,values = SPECS[ref]
    require(p['package']==package and set(values)<=set(p['parameters'].values()),code+' catalogue mismatch')
    require(p['totalStockNumber']>0 and p['stockNumber']>=p['totalStockNumber'],code+' unavailable')
    require(p['product_url'].startswith('https://item.szlcsc.com/') and p['product_url'].endswith(
            f"/{p['product_id']}.html"),code+' wrong item link')
    require(p['mount']==('Manual' if ref=='PZ1' else 'Bottom' if ref=='BT1' else 'Top'),ref+' placement')
    require(p['sale_unit']>0 and p['min_units']>0,code+' bad order quantities')
    require(p['specification'].startswith('https://') and p['drawing_pages'] and p['drawing_note']
            and re.fullmatch('[a-f0-9]{64}',p['drawing_sha256']),code+' drawing traceability')
    # Never accept a current rating from an unrelated field.
    if ref=='Y1':
        require(code=='C37635387' and p['mpn']=='XTM32032000JT00351006' and
                p['parameters'].get('等效串联电阻(ESR)')=='30Ω' and p['max_z_mm']==.8,
                'Y1 exact ESR, package and height')
    if ref=='C9':
        require(code=='C1525' and p['mpn']=='CL05B104KO5NNNC' and p['max_z_mm']==.55,
                'VDCIA 100 nF selection')
    if ref=='L2':
        require(p['parameters'].get('饱和电流(Isat)')=='230mA' and
                p['parameters'].get('额定电流')=='290mA', code+' saturation current')
    if ref=='PZ1':
        require((code,p['mpn'],p['catalog'])==('C56374388','FT-15T-6.0A1-26','蜂鸣片'),
                'Wired PZ1 selection')
    if ref=='U1':
        require((code,p['mpn'])==('C39831287','CH592F'),'CH592F package contract')
    if 'verified_url' in p:
        require(p['verified_url'].startswith('https://item.szlcsc.com/') and p['verified_url'].endswith(
                f"/{p['product_id']}.html"),code+' alternate product link')


def by_ref(snapshot):
    return {ref:p for p in snapshot['parts'] for ref in p['refs'].split(',')}


def read():
    return json.loads(MANIFEST.read_bytes())


def shopping_csv(snapshot):
    stream = io.StringIO(newline='')
    writer = csv.writer(stream,lineterminator='\n')
    writer.writerow(FIELDS)
    for p in snapshot['parts']:
        other = len(p['refs'].split(','))
        step = p['sale_unit']
        buy = max((other*5+step-1)//step,p['min_units'])*step
        writer.writerow([p['lcsc'],p['mpn'],p['vendor'],p['refs'],other,step,buy,
                         p['totalStockNumber'],p['checked_at'],p['spec'],p['land'],
                         LABELS[p['mount']],p['product_url'],p['specification'],
                         format(p['max_z_mm'],'.2f'),p['drawing_pages'],p['drawing_note'],p['native_land']])
    return stream.getvalue().encode('utf-8-sig')


def check_bom(snapshot):
    index = by_ref(snapshot)
    refs = Counter(ref for p in snapshot['parts'] for ref in p['refs'].split(','))
    require(len(snapshot['parts'])==len({p['lcsc'] for p in snapshot['parts']})==14,'Expected 14 unique products')
    require(len(index)==18 and set(refs.values())=={1},'Expected 18 unique assembly positions')
    for p in snapshot['parts']:
        verify(p)
    with (HERE/'bom.csv').open(encoding='utf-8-sig') as src:
        records = [r for r in csv.DictReader(src) if r['Designator']!='TP1-TP5']
        spare = [r for r in records if r['SMT_Side']=='DNP']
        require(sorted(r['Designator'] for r in spare)==['C10','C11'] and
                all(r['Quantity']=='0' and not r['LCSC_Part'] for r in spare),'RF tuning DNP')
        items = [r for r in records if r['SMT_Side']!='DNP']
    require(Counter(r['Designator'] for r in items)==refs,'Design BOM positions')
    for row in items:
        p = index[row['Designator']]
        require(row['LCSC_Part']==p['lcsc'] and row['Quantity']=='1' and row['MPN']==p['mpn']
                and row['Manufacturer']==p['vendor'],row['Designator']+' design selection')
    piezo = json.loads((PCB.parent/'3D/source/dimensions.json').read_bytes())['acoustics_piezo']
    require((index['PZ1']['lcsc'],index['PZ1']['mpn'],index['PZ1']['max_z_mm'])==
            (piezo['lcsc'],piezo['part_number'],piezo['plate_thickness_max']),'PZ1 vs assembly')
    require(index['PZ1']['land']=='PZ_DISC_15MM_WIRED','PZ1 land pattern id')
    return index


def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--refresh',action='store_true')
    parser.add_argument('--cache-dir',type=Path)
    args=parser.parse_args()
    snapshot=read()
    if args.refresh:
        for p in snapshot['parts']:
            get_page(p,args.cache_dir)
        snapshot['checked']=max(p['checked_at'] for p in snapshot['parts'])[:10]
    check_bom(snapshot)
    data=shopping_csv(snapshot)
    if args.refresh:
        MANIFEST.write_text(json.dumps(snapshot,indent=2,ensure_ascii=False)+'\n','utf8',newline='\n')
        CART.write_bytes(data)
    else:
        require(CART.read_text('utf-8-sig')==data.decode('utf-8-sig'),'Order list drift')
    print('PASS 14 LCSC models, 18 purchased parts including wired PZ1, 17 eligible SMT positions, C10/C11 DNP')
    for p in snapshot['parts']:
        print(p['refs'],p['lcsc'],p['mpn'],p['totalStockNumber'],p['checked_at'])


if __name__=='__main__':
    main()
