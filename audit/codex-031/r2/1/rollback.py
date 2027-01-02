"""Test reverse and forward application on an isolated Git index, including file modes."""
from pathlib import Path
import os,sys,tempfile,subprocess as sp
base="a5a945de8c9d88d0a9bc6b06c655b85309128d1a"
prod="app/src/main"
def git(*args,body=None):
 return sp.check_output(["git",*args],input=body,env=env)
def name(*args):return git(*args).decode().strip()
with tempfile.TemporaryDirectory() as root:
 env=dict(os.environ,GIT_INDEX_FILE=root+"/isolated")
 tip=name("log","-1","--format=%H",sys.argv[1] if len(sys.argv)>1 else "HEAD","--",prod)
 revs=name("rev-list","--reverse",base+".."+tip,"--",prod).splitlines()
 print('group\tfrom\trollback_to\ttree_start\ttree_reverse\ttree_forward\tfiles')
 for key,previous,rev in [(str(i),name("rev-parse",rev+"^"),rev) for i,rev in enumerate(revs,1)]+[("all",base,tip)]:
  patch=git("diff","--binary",previous,rev,"--",prod)
  git("read-tree",rev)
  start=name("rev-parse",rev+":"+prod)
  git("apply","--cached","--reverse","--whitespace=nowarn","-",body=patch)
  back=name("rev-parse",name("write-tree")+":"+prod)
  assert back==name("rev-parse",previous+":"+prod)
  git("apply","--cached","--whitespace=nowarn","-",body=patch)
  end=name("rev-parse",name("write-tree")+":"+prod)
  assert start==end
  print(key,rev,previous,start,back,end,len(name("diff","--name-only",previous,rev,"--",prod).splitlines()),sep="\t")
