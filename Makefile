.PHONY: run build test bench local
IMAGE ?= bondprecision

# One command: build (runs the full test suite inside the image) and run the end-to-end demo.
run: build
	docker run --rm $(IMAGE)

build:
	docker build -t $(IMAGE) .

test:
	mvn -B verify

bench:
	docker run --rm $(IMAGE) bench --instruments 20000 --seed 42 --rounds 3

local:
	mvn -B -q package && JAR=target/bondprecision.jar sh scripts/run-all.sh
