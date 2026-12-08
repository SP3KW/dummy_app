pipeline {
    agent any
    tools { jdk 'lab-jdk-21' }
    options { skipDefaultCheckout(true) }
    stages {
        stage('Checkout') { steps { checkout scm } }
        stage('Toolchain') { steps { sh 'java -version && ./mvnw -version' } }
        stage('Build and test') { steps { sh './mvnw -B clean verify && python3 scripts/package-release.py' } }
        stage('Archive') { steps { archiveArtifacts artifacts: 'target/*-database.zip,target/dummy-app.war,conf/release.txt', fingerprint: true } }
    }
    post { always { junit allowEmptyResults: true, testResults: 'target/surefire-reports/*.xml' } }
}
