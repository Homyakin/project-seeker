#!/usr/bin/env python3
# Python 3.11+; read-only inputs. The output path must be new.
# Solves absorbing Markov-chain equations directly instead of using the study recurrence.
from pathlib import Path
from fractions import Fraction as F
from decimal import Decimal, localcontext
import math,json,re,hashlib,tomllib,sys
if len(sys.argv) != 2:
 raise SystemExit('Usage: python3 final-math-independent.py NEW_OUTPUT_JSON')
R=Path(__file__).resolve().parents[2]; E=R/'documentation/raid-redesign-step-20-evidence'
hash=lambda b: hashlib.sha256(b).hexdigest()
raw=(E/'economy.json').read_bytes(); after=(E/'economy-after-clean.json').read_bytes(); assert raw==after
j=json.loads(raw,parse_float=Decimal); v=json.loads((E/'economy-validation.json').read_bytes())
v2=json.loads((E/'economy-after-clean-validation.json').read_bytes())
assert {k:x for k,x in v.items() if k!='reportPath'}=={k:x for k,x in v2.items() if k!='reportPath'}
props={}
for line in (R/'game/src/main/resources/application.properties').read_text().splitlines():
 m=re.fullmatch(r'\s*([^#!\s=:]+)\s*[=:]\s*(.*?)\s*',line)
 if m:props[m[1]]=m[2]
p='homyakin.seeker.item.storm-enhance.'
get=lambda key:float(props[p+key]); geti=lambda key:int(props[p+key])
assert j['repositoryProperties']=={k:x for k,x in props.items() if k.startswith((p,'homyakin.seeker.shop.','homyakin.seeker.event.anomaly.reward.'))}
q={'MAIN_HAND':16,'OFF_HAND':5,'BODY':10,'PANTS':7,'SHOES':4,'HELMET':4,'GLOVES':4}
coeff=(R/'game/src/main/java/ru/homyakin/seeker/game/item/storm/StormEnhanceSlotCoefficients.java').read_bytes()
assert dict((a,int(b)) for a,b in re.findall(r'PersonageSlot\.([A-Z_]+),\s*(\d+)',coeff.decode()))==q
slots=(R/'game/src/main/java/ru/homyakin/seeker/game/personage/models/PersonageSlot.java').read_bytes()
assert re.findall(r'^\s+([A-Z_]+)\(\d+,',slots.decode(),re.M)==list(q)
price=lambda n,z:max(1,(2*geti('base-cost')*z*geti('cost-multiplier-numerator')**n+4*geti('cost-multiplier-denominator')**n)//(8*geti('cost-multiplier-denominator')**n))
def odds(n):
 sw=geti('base-success-percent')*math.pow(get('success-multiplier'),n)
 peak=geti('failure-peak-level')
 fw=0 if n==0 else get('failure-base-weight')*math.pow(get('failure-grow-multiplier'),min(n,peak)-1)* (math.pow(get('failure-decay-multiplier'),n-peak) if n>peak else 1)
 rw=0 if n<geti('rollback-from-level') else get('rollback-base-weight')*math.pow(get('rollback-grow-multiplier'),n-geti('rollback-from-level'))
 total=sw+fw+rw
 if total<=0:return (100,0,0)
 s=math.floor(100*sw/total+.5);f=math.floor(100*fw/total+.5);r=100-s-f
 if r<0:
  over=-r;t=min(f,over);f-=t;s-=over-t;r=0
 if s<1:
  need=1-s;s=1
  if f>=need:f-=need
  else:r=max(0,r-(need-f));f=0
  r=100-s-f
 assert min(s,f,r)>=0 and s>=1 and s+f+r==100
 return s,f,r
groups=q|{'TWO_HANDED':21,'SYNTHETIC_ALL_SLOTS_FOR_NUMERIC_GUARD_ONLY':50}
maxprice=next(n for n in range(1000) if price(n,50)>2**31-1);assert maxprice==75==j['maxPriceSupportedStateLevel']
assert len(j['priceDomain'])==75
for n,row in enumerate(j['priceDomain']):
 assert row['currentLevel']==n
 assert row['probabilities']==dict(zip(('successPercent','failurePercent','rollbackPercent'),odds(n)))
 assert row['costs']=={k:price(n,z) for k,z in groups.items()}
trans='Step123ReferenceEconomy/v1\n'+''.join(f'{k}={props[k]}\n' for k in sorted(props) if k.startswith(p))+f'maxPriceSupportedStateLevel={maxprice}\n'
for n in range(maxprice):
 trans+=f'{n}:'+','.join(map(str,odds(n)))+'\n'
 for mask in range(1,128):trans+=f'{mask}={price(n,sum(z for i,z in enumerate(q.values()) if mask&(1<<i)))}\n'
fp=hash(trans.encode());assert fp==j['stormObservableFingerprint']==v['independentObservableFingerprint']
# Independent absorbing Markov-chain equations: solve (I-Q)E=reward by rational Gauss-Jordan elimination.
# Ten right-hand sides share a matrix: attempt count and nine independently rounded item costs.
def solve(L):
 names=['attempts']+list(groups)
 A=[]
 for n in range(L):
  s,f,r=odds(n);row=[F(0) for _ in range(L)]
  row[n]=F(100-f)
  if n:row[n-1]=F(-r)
  if n+1<L:row[n+1]=F(-s)
  row += [F(100)]+[F(100*price(n,z)) for z in groups.values()]
  A.append(row)
 for c in range(L):
  pivot=next(k for k in range(c,L) if A[k][c]);A[c],A[pivot]=A[pivot],A[c]
  factor=A[c][c];A[c]=[x/factor for x in A[c]]
  for k in range(L):
   if k!=c and A[k][c]:
    factor=A[k][c];A[k]=[a-factor*b for a,b in zip(A[k],A[c])]
 return dict(zip(names,A[0][L:]))
results={};maxerr=Decimal(0);comparisons=0
with localcontext() as ctx:
 ctx.prec=100
 def check(actual,expected):
  global maxerr,comparisons
  exact=Decimal(expected.numerator)/Decimal(expected.denominator)
  err=abs(Decimal(actual)-exact)/max(Decimal(1),abs(exact))
  assert err<Decimal('1e-30'),(actual,str(exact),str(err))
  maxerr=max(maxerr,err);comparisons+=1
 for t in [3,6,8,10,20]:
  solved=solve(t);results[t]={key:str(x) for key,x in solved.items()}
  assert str(solved['attempts'])==v['exactRationalAttemptsFromZero'][str(t)]
  for key in groups:
   row=next(r for r in j['firstPassageExpectationsFromZero'][key] if r['target']==t)
   check(row['attempts'],solved['attempts']);check(row['stormShards'],solved[key])
   assert str(solved[key])==v['exactRationalShardsFromZero'][key][str(t)]
  seven=sum(solved[k] for k in q);six=solved['TWO_HANDED']+sum(solved[k] for k in q if k not in ('MAIN_HAND','OFF_HAND'))
  row=next(r for r in j['wholeSetExpectationsNotSyntheticAllSlotItem'] if r['target']==t)
  check(row['sevenIndependentItemsShards'],seven);check(row['sixIndependentItemsWithTwoHandedShards'],six)
  assert seven!=solved['SYNTHETIC_ALL_SLOTS_FOR_NUMERIC_GUARD_ONLY']
  results[t]['seven']=str(seven);results[t]['six']=str(six)
rarities=['COMMON','UNCOMMON','RARE','EPIC','LEGENDARY'];sp='homyakin.seeker.shop.'
buy={r:int(props[sp+r.lower()+'Price']) for r in rarities};sell={r:buy[r]//int(props[sp+'sellDiscountDivider']) for r in rarities};upgrade={r:buy[rarities[i+1]]*3//2 for i,r in enumerate(rarities[:-1])}
assert j['buyingPrices']==buy|{'RANDOM':int(props[sp+'randomPrice'])}
assert j['sellingPricesByConfiguredDivider']==sell
assert j['upgradePricesByCurrentServiceFormula']==upgrade
assert j['specificObjectPrices']=={'oneSlot':2*buy['COMMON'],'twoSlots':4*buy['COMMON']}
shop_source=(R/'game/src/main/java/ru/homyakin/seeker/game/random/item/infra/config/pool/ItemRandomSpringConfig.java').read_text()
weights={a:int(b) for a,b in re.findall(r'shopRarityProbabilities.put\(ItemRarity.([A-Z]+), (\d+)\)',shop_source)}
ev=sum(F(sell[r]*weights[r],sum(weights.values())) for r in rarities);assert ev==F(295,4) and ev<buy['UNCOMMON']
for i,r in enumerate(rarities):
 assert sell[r]<buy[r]
 for k in range(i+1,len(rarities)):
  assert sell[rarities[k]]<buy[r]+sum(upgrade[rarities[a]] for a in range(i,k))
items=[]
for file in ('item_objects.toml','default_items.toml'):
 items+=tomllib.loads((R/'game/src/main/resources/game-data/catalog/scaling_v5'/file).read_text())['item']
assert len(items)==70 and len({x['code'] for x in items})==70
statchecks=0;minimum_progression_limit=2**31-1
for item in items:
 bases=[item['health']]+[a['attack'] for a in item.get('attacks',[])]+([item['defense']['defense']] if 'defense' in item else [])
 assert any(b>0 for b in bases)
 for b in bases:
  assert b==0 or b>=60
  if b>0:minimum_progression_limit=min(minimum_progression_limit,min(2**31-1,(60*((2**31-1)-b+1)-31)//b))
  for level in range(76):
   val=b+(level*b+30)//60; assert 0<=val<=2**31-1
   statchecks+=1
assert minimum_progression_limit>75
assert v['reportSha256']==hash(raw) and v['slotCoefficientsSourceSha256']==hash(coeff) and v['slotEnumSourceSha256']==hash(slots)
assert v['repositoryPropertiesSha256']==hash((R/'game/src/main/resources/application.properties').read_bytes())
assert v['readerSha256']==hash((E/'validate-economy.mjs').read_bytes())
out={'status':'PASS','method':'Direct exact rational absorbing-chain linear systems; independent Python verifier, no Maven/database/bot','priceLevels':75,'prices':675,'allMaskPrices':9525,'probabilityRows':75,'groupExpectations':45,'wholeSetExpectations':10,'scalarExpectationComparisons':comparisons,'maxRelativeErrorAgainstRawDecimal128Json':str(maxerr),'fingerprint':fp,'reportSha256':hash(raw),'afterCleanByteIdentical':True,'priceBoundary':{'level74allSlots':price(74,50),'level75allSlots':price(75,50)},'catalogObjectsAndDefaults':len(items),'catalogStatChecks':statchecks,'minimumCatalogStatStateLimit':minimum_progression_limit,'shopRandomExpectedResale':str(ev),'expectations':results}
with Path(sys.argv[1]).open('x') as output:
 output.write(json.dumps(out,ensure_ascii=False,indent=2)+'\n')
print(json.dumps({k:v for k,v in out.items() if k!='expectations'},ensure_ascii=False,indent=2))
