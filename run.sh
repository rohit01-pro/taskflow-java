#!/bin/sh
# usage: ./run.sh test | ./run.sh serve [port]
set -e
rm -rf out && javac -Xlint:all -d out src/taskflow/*.java test/taskflow/*.java
if [ "$1" = "serve" ]; then java -cp out taskflow.ApiServer $2; else java -cp out taskflow.AllTests; fi
