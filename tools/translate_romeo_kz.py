#!/usr/bin/env python3
"""OPTIONAL: generate a complete, new Kazakh translation of the English public-domain Romeo and Juliet.
Requires Python 3.9+, an OpenAI API key (separately billed) and internet access.
Output is machine-translated and MUST be reviewed for literary quality before publication.
Usage (PowerShell): $env:OPENAI_API_KEY='...' ; python tools/translate_romeo_kz.py
"""
import json,os,sys,time,urllib.request
from pathlib import Path

SOURCE='https://www.gutenberg.org/cache/epub/1513/pg1513.txt'
MODEL=os.environ.get('STORY_TRANSLATE_MODEL','gpt-4.1-mini')
ROOT=Path(__file__).resolve().parent
CHECKPOINT=ROOT/'romeo_kz_checkpoint.json'
OUTPUT=ROOT/'romeo-juliet-kz-full.txt'

def download():
    req=urllib.request.Request(SOURCE,headers={'User-Agent':'ParaQ-educational/1.0'})
    with urllib.request.urlopen(req,timeout=30) as r: raw=r.read().decode('utf-8-sig')
    st=raw.find('*** START OF THE PROJECT GUTENBERG EBOOK')
    ed=raw.find('*** END OF THE PROJECT GUTENBERG EBOOK')
    if st==-1 or ed==-1:raise ValueError('Project Gutenberg text markers missing')
    body=raw[raw.find('\n',st)+1:ed].strip()
    if len(body)<100_000:raise ValueError('The downloaded book seems incomplete')
    return body

def chunks(text,limit=3600):
    # Split at line boundaries, preserving all source content exactly in order.
    result=[];acc=''
    for line in text.splitlines(keepends=True):
        if len(acc)+len(line)>limit and acc:
            result.append(acc);acc=''
        while len(line)>limit:
            result.append(line[:limit]);line=line[limit:]
        acc+=line
    if acc:result.append(acc)
    return result

def translate(chunk,number,total,key):
    prompt=("Translate the following ORIGINAL public-domain Shakespeare play passage from English into fluent literary Kazakh. "
            "Keep every scene title, stage direction, speaker name, and line of dialogue; do not summarize, skip or add plot. "
            "Preserve meaning, relationships, act/scene boundaries and the original order. "
            "Translate dialogue naturally into Cyrillic Kazakh; speaker names consistently: Ромео, Джульетта, Меркуцио, Тибальт. "
            "Return ONLY the Kazakh translation. Passage "+str(number+1)+" of "+str(total)+":\n\n"+chunk)
    payload=json.dumps({'model':MODEL,'max_completion_tokens':2800,'messages':[{'role':'user','content':prompt}]}).encode()
    req=urllib.request.Request('https://api.openai.com/v1/chat/completions',payload,headers={'Authorization':'Bearer '+key,'Content-Type':'application/json'})
    with urllib.request.urlopen(req,timeout=90) as response:data=json.loads(response.read())
    text=data['choices'][0]['message']['content'].strip()
    if len(text)<max(80,len(chunk)//7):raise ValueError('Suspiciously short translation')
    return text

def main():
    key=os.environ.get('OPENAI_API_KEY')
    if not key:sys.exit('Set OPENAI_API_KEY in your own terminal. ChatGPT Plus does not include API credits.')
    body=download();parts=chunks(body)
    translated=json.loads(CHECKPOINT.read_text(encoding='utf-8')) if CHECKPOINT.exists() else []
    print('Source characters:',len(body),'parts:',len(parts),'completed:',len(translated))
    for i in range(len(translated),len(parts)):
        for attempt in range(3):
            try:out=translate(parts[i],i,len(parts),key);break
            except Exception as e:
                if attempt==2:raise
                print('Retrying part',i+1,type(e).__name__);time.sleep(5*(attempt+1))
        translated.append(out)
        CHECKPOINT.write_text(json.dumps(translated,ensure_ascii=False,indent=1),encoding='utf-8')
        print('Translated',i+1,'/',len(parts))
    result='\n\n'.join(translated)
    if len(result)<50_000:raise ValueError('Output too short; review checkpoint')
    OUTPUT.write_text(result,encoding='utf-8')
    print('COMPLETE:',OUTPUT,'characters:',len(result),'Review before publishing.')

if __name__=='__main__':main()
