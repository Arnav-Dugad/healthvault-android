"""Prints failed tests from JUnit XML reports: python tools/failures.py <folder>"""
import sys, glob, xml.etree.ElementTree as ET
total = bad = 0
for f in glob.glob(sys.argv[1] + '/**/*.xml', recursive=True):
    for c in ET.parse(f).getroot().iter('testcase'):
        total += 1
        for x in list(c.findall('failure')) + list(c.findall('error')):
            bad += 1; print(c.get('classname').split('.')[-1] + '.' + c.get('name')); t = (x.text or '').split('\n')
            print('   ', t[0][:300]); [print('   ', l.strip()) for l in t if 'Test.kt' in l or 'Caused by' in l][:4]
print(f'{total} tests, {bad} failed')
