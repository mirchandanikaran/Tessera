"""
Writes the keyboard's two word lists into the app.

    python3 tools/make_words.py path/to/main_en.dict

main_en.dict is the English list inside LatinIME, Android's open-source keyboard (res/raw in its APK, Apache 2.0).
The Hinglish list is tools/hinglish.txt. Both come out in the same form: a line "=N" gives how common the words
after it are, from 0 to 255, most common first.
"""
import os, re, sys
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import aosp_dict

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, '..', 'app', 'src', 'main', 'assets')
LEAST = 60  # rarer words than this are mostly names and foreign words, and would crowd out the ones people mean


def write(name, groups):
    with open(os.path.join(OUT, name), 'w', encoding='utf-8') as f:
        for n in sorted(groups, reverse=True):
            f.write(f'={n}\n' + ' '.join(sorted(groups[n])) + '\n')
    print(name, sum(map(len, groups.values())), 'words')


os.makedirs(OUT, exist_ok=True)
english = {}
for word, (f, _, rude) in aosp_dict.read(sys.argv[1])[1].items():
    if f >= LEAST and not rude and len(word) > 1 and re.fullmatch(r"[^\W\d_]+(?:'[^\W\d_]+)*'?", word):
        english.setdefault(f, []).append(word)
write('words.txt', english)

hinglish, seen, ranks, n = {}, set(), {}, 0
for line in open(os.path.join(HERE, 'hinglish.txt'), encoding='utf-8'):
    line = line.strip()
    if line.startswith('='): n = int(line[1:])
    elif line and not line.startswith('#'):
        for word in line.split():
            if len(word) < 2 or word in seen: continue
            seen.add(word)
            # "theek" and "thek" are the same swipe, so the spelling listed first has to rank higher.
            path = re.sub(r'(.)\1+', r'\1', re.sub('[^a-z]', '', word.lower()))
            ranks[path] = min(n, ranks.get(path, 256) - 1)
            hinglish.setdefault(ranks[path], []).append(word)
write('hinglish.txt', hinglish)
